package dev.orderbook.engine.journal;

import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.Command;
import dev.orderbook.engine.model.ModifyOrder;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OrderType;
import dev.orderbook.engine.model.Side;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Append-only binary command journal written in sequence order on the matching thread
 * before applying each command.
 *
 * Durability modes:
 * - BUFFERED: flushes to OS page cache periodically; very fast, but recent commands can be
 *   lost on power loss or hard crash.
 * - FSYNC: forces every command record to disk via FileDescriptor.sync(); much safer but
 *   orders of magnitude slower.
 */
public final class CommandJournal implements Closeable {
    public enum Durability {
        BUFFERED,
        FSYNC
    }

    static final byte TYPE_NEW = 1;
    static final byte TYPE_CANCEL = 2;
    static final byte TYPE_MODIFY = 3;

    private final Path path;
    private final Durability durability;
    private final FileOutputStream fos;
    private final DataOutputStream out;
    private long recordCount;
    private long flushEvery = 64;

    public CommandJournal(Path path, Durability durability) {
        this.path = path;
        this.durability = durability;
        try {
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            this.fos = new FileOutputStream(path.toFile(), true);
            this.out = new DataOutputStream(new BufferedOutputStream(fos, 64 * 1024));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to open command journal at " + path, e);
        }
    }

    public Path path() {
        return path;
    }

    public Durability durability() {
        return durability;
    }

    public long recordCount() {
        return recordCount;
    }

    public void append(long seq, Command command) {
        try {
            if (command instanceof NewOrder n) {
                out.writeByte(TYPE_NEW);
                out.writeLong(seq);
                out.writeUTF(n.clientOrderId() == null ? "" : n.clientOrderId());
                out.writeUTF(n.symbol() == null ? "" : n.symbol());
                out.writeByte(n.side() == null ? -1 : n.side().ordinal());
                out.writeByte(n.type() == null ? -1 : n.type().ordinal());
                out.writeLong(n.price());
                out.writeLong(n.quantity());
            } else if (command instanceof CancelOrder c) {
                out.writeByte(TYPE_CANCEL);
                out.writeLong(seq);
                out.writeUTF(c.symbol() == null ? "" : c.symbol());
                out.writeLong(c.orderId());
            } else if (command instanceof ModifyOrder m) {
                out.writeByte(TYPE_MODIFY);
                out.writeLong(seq);
                out.writeUTF(m.symbol() == null ? "" : m.symbol());
                out.writeLong(m.orderId());
                out.writeLong(m.newPrice());
                out.writeLong(m.newQuantity());
            } else {
                throw new IllegalArgumentException("Unsupported command type: " + command.getClass());
            }

            recordCount++;
            if (durability == Durability.FSYNC) {
                out.flush();
                fos.getFD().sync();
            } else if (recordCount % flushEvery == 0) {
                out.flush();
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to append to journal", e);
        }
    }

    public void flush() {
        try {
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to flush journal", e);
        }
    }

    @Override
    public void close() {
        try {
            out.flush();
            out.close();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to close journal", e);
        }
    }

    static Side sideFromOrdinal(byte ordinal) {
        Side[] values = Side.values();
        return (ordinal >= 0 && ordinal < values.length) ? values[ordinal] : null;
    }

    static OrderType orderTypeFromOrdinal(byte ordinal) {
        OrderType[] values = OrderType.values();
        return (ordinal >= 0 && ordinal < values.length) ? values[ordinal] : null;
    }
}
