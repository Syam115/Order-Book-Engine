package dev.orderbook.benchmarks;

import dev.orderbook.engine.journal.CommandJournal;
import dev.orderbook.engine.matching.DefaultMatchingEngine;
import dev.orderbook.engine.matching.EventSink;
import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.Command;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OrderType;
import dev.orderbook.engine.model.RejectReason;
import dev.orderbook.engine.model.Side;
import org.HdrHistogram.Histogram;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

/**
 * Fixed-rate load generator using HdrHistogram to measure engine latency without
 * coordinated omission (records latency relative to scheduled send time, not just
 * actual start time).
 *
 * Realistic mix: 60% new limit, 35% cancel, 5% market.
 */
public final class LoadGenerator {
    private static final EventSink NO_OP = new EventSink() {
        @Override public void accepted(long seq, long orderId) {}
        @Override public void rejected(long seq, long orderId, RejectReason reason) {}
        @Override public void trade(long seq, long makerId, long takerId, long price, long qty) {}
        @Override public void cancelled(long seq, long orderId, long remainingQty) {}
    };

    public static void main(String[] args) throws Exception {
        int totalOps = args.length > 0 ? Integer.parseInt(args[0]) : 500_000;
        long targetOpsPerSec = args.length > 1 ? Long.parseLong(args[1]) : 250_000L;
        boolean withJournal = args.length > 2 && Boolean.parseBoolean(args[2]);

        DefaultMatchingEngine engine = new DefaultMatchingEngine(List.of("ABC", "XYZ", "INFY"));
        CommandJournal journal = null;
        Path tempJournal = null;
        if (withJournal) {
            tempJournal = Files.createTempFile("bench-journal-", ".bin");
            journal = new CommandJournal(tempJournal, CommandJournal.Durability.BUFFERED);
        }

        // Warmup
        Random rng = new Random(99L);
        for (int i = 0; i < 50_000; i++) {
            Side side = rng.nextBoolean() ? Side.BUY : Side.SELL;
            long price = side == Side.BUY ? 9950 + rng.nextInt(55) : 9995 + rng.nextInt(55);
            engine.submit(new NewOrder("w-" + i, "ABC", side, OrderType.LIMIT, price, 10 + rng.nextInt(40)), NO_OP);
        }

        Histogram histogram = new Histogram(1L, 60_000_000_000L, 3);
        long intervalNanos = 1_000_000_000L / targetOpsPerSec;
        long startNanos = System.nanoTime();
        long scheduledNanos = startNanos;

        for (int i = 0; i < totalOps; i++) {
            while (System.nanoTime() < scheduledNanos) {
                Thread.onSpinWait();
            }
            int roll = rng.nextInt(100);
            Command cmd;
            if (roll < 60) {
                Side side = rng.nextBoolean() ? Side.BUY : Side.SELL;
                long price = side == Side.BUY ? 9950 + rng.nextInt(55) : 9995 + rng.nextInt(55);
                cmd = new NewOrder("o-" + i, "ABC", side, OrderType.LIMIT, price, 1 + rng.nextInt(50));
            } else if (roll < 95 && engine.lastOrderId() > 10) {
                long targetId = Math.max(1, engine.lastOrderId() - rng.nextInt(256));
                cmd = new CancelOrder("ABC", targetId);
            } else {
                Side side = rng.nextBoolean() ? Side.BUY : Side.SELL;
                cmd = new NewOrder("m-" + i, "ABC", side, OrderType.MARKET, 0, 1 + rng.nextInt(50));
            }

            if (journal != null) {
                journal.append(engine.lastSeq() + 1, cmd);
            }
            engine.apply(cmd, NO_OP);
            long latencyNanos = System.nanoTime() - scheduledNanos;
            histogram.recordValue(Math.max(1L, latencyNanos));
            scheduledNanos += intervalNanos;
        }

        long elapsedNanos = System.nanoTime() - startNanos;
        double throughput = totalOps / (elapsedNanos / 1_000_000_000.0);

        if (journal != null) {
            journal.close();
            Files.deleteIfExists(tempJournal);
        }

        System.out.printf("Mode: %s | Ops: %d | Target: %d/s | Actual: %.0f cmds/sec%n",
                withJournal ? "Engine+BufferedJournal" : "EngineOnly",
                totalOps, targetOpsPerSec, throughput);
        System.out.printf("Latency (us): p50=%.2f | p99=%.2f | p99.9=%.2f | max=%.2f%n",
                histogram.getValueAtPercentile(50.0) / 1_000.0,
                histogram.getValueAtPercentile(99.0) / 1_000.0,
                histogram.getValueAtPercentile(99.9) / 1_000.0,
                histogram.getMaxValue() / 1_000.0);
        System.out.printf("JVM: %s (%s) | CPUs: %d | MaxHeapMB: %d%n",
                System.getProperty("java.version"),
                System.getProperty("java.vm.name"),
                Runtime.getRuntime().availableProcessors(),
                Runtime.getRuntime().maxMemory() / (1024 * 1024));
    }
}
