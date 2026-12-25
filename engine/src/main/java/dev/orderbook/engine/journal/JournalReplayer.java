package dev.orderbook.engine.journal;

import dev.orderbook.engine.matching.DefaultMatchingEngine;
import dev.orderbook.engine.matching.EventSink;
import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.Command;
import dev.orderbook.engine.model.ModifyOrder;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OrderType;
import dev.orderbook.engine.model.Side;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Replays a binary command journal in sequence order into a fresh MatchingEngine
 * to deterministically reconstruct the exact order book state.
 */
public final class JournalReplayer {
    private JournalReplayer() {
    }

    public static long replay(Path journalPath, DefaultMatchingEngine engine, EventSink out) {
        if (!Files.exists(journalPath)) {
            return 0L;
        }
        long count = 0L;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(journalPath.toFile()), 64 * 1024))) {
            while (true) {
                int type;
                try {
                    type = in.readUnsignedByte();
                } catch (EOFException eof) {
                    break;
                }
                // Sequence number recorded when originally appended.
                in.readLong();
                Command cmd = switch (type) {
                    case CommandJournal.TYPE_NEW -> {
                        String clientOrderId = in.readUTF();
                        String symbol = in.readUTF();
                        Side side = CommandJournal.sideFromOrdinal(in.readByte());
                        OrderType orderType = CommandJournal.orderTypeFromOrdinal(in.readByte());
                        long price = in.readLong();
                        long quantity = in.readLong();
                        yield new NewOrder(clientOrderId, symbol, side, orderType, price, quantity);
                    }
                    case CommandJournal.TYPE_CANCEL -> {
                        String symbol = in.readUTF();
                        long orderId = in.readLong();
                        yield new CancelOrder(symbol, orderId);
                    }
                    case CommandJournal.TYPE_MODIFY -> {
                        String symbol = in.readUTF();
                        long orderId = in.readLong();
                        long newPrice = in.readLong();
                        long newQuantity = in.readLong();
                        yield new ModifyOrder(symbol, orderId, newPrice, newQuantity);
                    }
                    default -> throw new IOException("Corrupt journal record type: " + type);
                };
                engine.apply(cmd, out);
                count++;
            }
        } catch (EOFException truncated) {
            // Tail record truncated during hard crash; stop at last complete record.
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to replay journal " + journalPath, e);
        }
        return count;
    }
}
