package dev.orderbook.engine.journal;

import dev.orderbook.engine.matching.DefaultMatchingEngine;
import dev.orderbook.engine.matching.EventSink;
import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.Command;
import dev.orderbook.engine.model.ModifyOrder;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OrderType;
import dev.orderbook.engine.model.RejectReason;
import dev.orderbook.engine.model.Side;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JournalReplayTest {
    private static final class TradeCounter implements EventSink {
        long trades;
        long checksum;

        @Override
        public void accepted(long seq, long orderId) {}

        @Override
        public void rejected(long seq, long orderId, RejectReason reason) {}

        @Override
        public void trade(long seq, long makerId, long takerId, long price, long qty) {
            trades++;
            checksum = checksum * 31L + (makerId ^ takerId ^ price ^ qty);
        }

        @Override
        public void cancelled(long seq, long orderId, long remainingQty) {}
    }

    @Test
    void replays100kCommandsToIdenticalOrderBook(@TempDir Path tempDir) {
        Path journalFile = tempDir.resolve("commands.journal");
        List<String> symbols = List.of("ABC", "XYZ", "INFY");
        DefaultMatchingEngine original = new DefaultMatchingEngine(symbols);
        TradeCounter originalCounter = new TradeCounter();
        Random rng = new Random(12345L);

        int totalCommands = 100_000;
        long cid = 1L;
        try (CommandJournal journal = new CommandJournal(journalFile, CommandJournal.Durability.BUFFERED)) {
            for (int i = 0; i < totalCommands; i++) {
                String sym = symbols.get(rng.nextInt(symbols.size()));
                int roll = rng.nextInt(100);
                Command cmd;
                if (roll < 60) {
                    Side side = rng.nextBoolean() ? Side.BUY : Side.SELL;
                    OrderType type = roll < 5 ? OrderType.MARKET : OrderType.LIMIT;
                    long price = type == OrderType.MARKET ? 0 : 9900 + rng.nextInt(200);
                    long qty = 1 + rng.nextInt(100);
                    cmd = new NewOrder("c-" + (cid++), sym, side, type, price, qty);
                } else if (roll < 90 && original.lastOrderId() > 0) {
                    long orderId = 1 + rng.nextInt((int) original.lastOrderId());
                    cmd = new CancelOrder(sym, orderId);
                } else if (original.lastOrderId() > 0) {
                    long orderId = 1 + rng.nextInt((int) original.lastOrderId());
                    cmd = new ModifyOrder(sym, orderId, 9900 + rng.nextInt(200), 1 + rng.nextInt(100));
                } else {
                    cmd = new NewOrder("c-" + (cid++), sym, Side.BUY, OrderType.LIMIT, 10000, 10);
                }
                journal.append(original.lastSeq() + 1, cmd);
                original.apply(cmd, originalCounter);
            }
        }

        DefaultMatchingEngine replayed = new DefaultMatchingEngine(symbols);
        TradeCounter replayedCounter = new TradeCounter();
        long replayedCount = JournalReplayer.replay(journalFile, replayed, replayedCounter);

        assertEquals(totalCommands, replayedCount);
        assertEquals(originalCounter.trades, replayedCounter.trades);
        assertEquals(originalCounter.checksum, replayedCounter.checksum);
        assertEquals(original.canonicalState(), replayed.canonicalState());
        replayed.checkInvariants();
    }
}
