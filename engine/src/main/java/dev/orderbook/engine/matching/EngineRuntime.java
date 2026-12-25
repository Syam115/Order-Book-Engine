package dev.orderbook.engine.matching;

import dev.orderbook.engine.journal.CommandJournal;
import dev.orderbook.engine.journal.JournalReplayer;
import dev.orderbook.engine.model.BookSnapshot;
import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.Command;
import dev.orderbook.engine.model.EngineEvent;
import dev.orderbook.engine.model.ModifyOrder;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OpenOrderView;
import dev.orderbook.engine.model.RejectReason;

import java.io.Closeable;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs a single-threaded matching engine isolated behind bounded input/output queues.
 *
 * Threading guarantees:
 * - Only the matching thread mutates DefaultMatchingEngine and CommandJournal.
 * - Callers submit commands via trySubmit/submitAsync; if the input queue is full,
 *   submission is immediately rejected (no silent loss, no unbounded memory growth).
 * - When the output queue is full, the matching thread applies backpressure (waits)
 *   rather than dropping trades silently.
 * - Readers inspect immutable published BookSnapshot copies via latestSnapshot().
 */
public final class EngineRuntime implements Closeable {
    public record StatsSnapshot(
            long commandsProcessed,
            long tradesExecuted,
            long rejectedCommands,
            long inputQueueSize,
            int inputQueueCapacity,
            long outputQueueSize,
            int outputQueueCapacity,
            long outputBackpressureWaits,
            double throughputCmdsPerSec,
            long p50Nanos,
            long p99Nanos,
            long p999Nanos) {
    }

    public record CommandOutcome(
            boolean accepted,
            long seq,
            long orderId,
            RejectReason rejectReason,
            int tradeCount) {
    }

    private static final class Envelope {
        final Command command;
        final CompletableFuture<CommandOutcome> future;
        final long enqueuedNanos;

        Envelope(Command command, CompletableFuture<CommandOutcome> future, long enqueuedNanos) {
            this.command = command;
            this.future = future;
            this.enqueuedNanos = enqueuedNanos;
        }
    }

    private final DefaultMatchingEngine engine;
    private final ArrayBlockingQueue<Envelope> inputQueue;
    private final ArrayBlockingQueue<EngineEvent> outputQueue;
    private final CommandJournal journal;
    private final int snapshotDepth;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicReference<Map<String, BookSnapshot>> latestSnapshots = new AtomicReference<>(Map.of());
    private final AtomicReference<Map<String, List<OpenOrderView>>> latestOpenOrders = new AtomicReference<>(Map.of());
    private final AtomicLong commandsProcessed = new AtomicLong();
    private final AtomicLong tradesExecuted = new AtomicLong();
    private final AtomicLong rejectedCommands = new AtomicLong();
    private final AtomicLong outputBackpressureWaits = new AtomicLong();
    private final AtomicLong replayedCommands = new AtomicLong();

    private final long[] latencySamples = new long[8192];
    private int latencyWriteIdx = 0;
    private int latencySampleCount = 0;
    private volatile long lastSnapshotUpdateNanos = 0L;
    private final long startNanos;

    private Thread matchingThread;
    private volatile boolean publishSnapshots = true;
    private volatile int tradeIdOffset = 0;

    public EngineRuntime(
            Collection<String> symbols,
            int inputQueueCapacity,
            int outputQueueCapacity,
            Path journalPath,
            CommandJournal.Durability durability,
            int snapshotDepth) {
        this.engine = new DefaultMatchingEngine(symbols);
        this.inputQueue = new ArrayBlockingQueue<>(inputQueueCapacity);
        this.outputQueue = new ArrayBlockingQueue<>(outputQueueCapacity);
        this.snapshotDepth = snapshotDepth;
        this.startNanos = System.nanoTime();

        if (journalPath != null) {
            // Replay existing journal before opening for append so restarts rebuild identical state.
            long count = JournalReplayer.replay(journalPath, engine, new NoOpSink());
            replayedCommands.set(count);
            this.journal = new CommandJournal(journalPath, durability);
        } else {
            this.journal = null;
        }
        publishAllSnapshots();
    }

    public void start() {
        if (running.compareAndSet(false, true)) {
            matchingThread = new Thread(this::runLoop, "matching-engine");
            matchingThread.setDaemon(true);
            matchingThread.start();
        }
    }

    public Set<String> symbols() {
        return engine.symbols();
    }

    public long replayedCommands() {
        return replayedCommands.get();
    }

    public ArrayBlockingQueue<EngineEvent> outputQueue() {
        return outputQueue;
    }

    public void setPublishSnapshots(boolean publishSnapshots) {
        this.publishSnapshots = publishSnapshots;
    }

    public CompletableFuture<CommandOutcome> submit(Command command) {
        CompletableFuture<CommandOutcome> future = new CompletableFuture<>();
        if (!running.get()) {
            future.complete(new CommandOutcome(false, 0L, 0L, RejectReason.QUEUE_FULL, 0));
            return future;
        }
        boolean enqueued = inputQueue.offer(new Envelope(command, future, System.nanoTime()));
        if (!enqueued) {
            rejectedCommands.incrementAndGet();
            future.complete(new CommandOutcome(false, 0L, 0L, RejectReason.QUEUE_FULL, 0));
        }
        return future;
    }

    public BookSnapshot latestSnapshot(String symbol) {
        return latestSnapshots.get().get(symbol);
    }

    public List<OpenOrderView> latestOpenOrders(String symbol) {
        return latestOpenOrders.get().getOrDefault(symbol, List.of());
    }

    public StatsSnapshot stats() {
        long processed = commandsProcessed.get();
        double elapsedSec = Math.max(0.001, (System.nanoTime() - startNanos) / 1_000_000_000.0);
        long p50 = 0, p99 = 0, p999 = 0;
        long[] copy;
        synchronized (latencySamples) {
            int n = latencySampleCount;
            if (n > 0) {
                copy = Arrays.copyOf(latencySamples, n);
                Arrays.sort(copy);
                p50 = percentile(copy, 0.50);
                p99 = percentile(copy, 0.99);
                p999 = percentile(copy, 0.999);
            }
        }
        return new StatsSnapshot(
                processed,
                tradesExecuted.get(),
                rejectedCommands.get(),
                inputQueue.size(),
                inputQueue.remainingCapacity() + inputQueue.size(),
                outputQueue.size(),
                outputQueue.remainingCapacity() + outputQueue.size(),
                outputBackpressureWaits.get(),
                processed / elapsedSec,
                p50,
                p99,
                p999
        );
    }

    private void runLoop() {
        while (running.get() || !inputQueue.isEmpty()) {
            Envelope env;
            try {
                env = inputQueue.poll(5, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (env == null) {
                continue;
            }
            processEnvelope(env);
        }
    }

    private void processEnvelope(Envelope env) {
        long start = System.nanoTime();
        Command cmd = env.command;
        if (journal != null) {
            journal.append(engine.lastSeq() + 1, cmd);
        }

        String symbol = cmd.symbol();
        final boolean[] accepted = {true};
        final long[] outcomeSeq = {0L};
        final long[] outcomeOrderId = {0L};
        final RejectReason[] rejectReason = {null};
        final int[] tradeCount = {0};

        EventSink sink = new EventSink() {
            @Override
            public void accepted(long seq, long orderId) {
                outcomeSeq[0] = seq;
                outcomeOrderId[0] = orderId;
                if (cmd instanceof NewOrder n) {
                    emit(new EngineEvent.Accepted(seq, n.symbol(), orderId, n.clientOrderId(), n.side(), n.type(), n.price(), n.quantity()));
                }
            }

            @Override
            public void rejected(long seq, long orderId, RejectReason reason) {
                accepted[0] = false;
                outcomeSeq[0] = seq;
                outcomeOrderId[0] = orderId;
                rejectReason[0] = reason;
                rejectedCommands.incrementAndGet();
                String cid = (cmd instanceof NewOrder n) ? n.clientOrderId() : "";
                emit(new EngineEvent.Rejected(seq, symbol, orderId, cid, reason));
            }

            @Override
            public void trade(long seq, long makerId, long takerId, long price, long qty) {
                tradeCount[0]++;
                long tradeId = engine.allocateNextTradeId();
                tradesExecuted.incrementAndGet();
                emit(new EngineEvent.TradeExecuted(seq, tradeId, symbol, makerId, takerId, price, qty));
            }

            @Override
            public void cancelled(long seq, long orderId, long remainingQty) {
                if (outcomeSeq[0] == 0L) {
                    outcomeSeq[0] = seq;
                    outcomeOrderId[0] = orderId;
                }
                emit(new EngineEvent.Cancelled(seq, symbol, orderId, remainingQty));
            }

            @Override
            public void modified(long seq, long orderId, long newPrice, long newQty, boolean lostPriority) {
                if (outcomeSeq[0] == 0L) {
                    outcomeSeq[0] = seq;
                    outcomeOrderId[0] = orderId;
                }
                emit(new EngineEvent.Modified(seq, symbol, orderId, newPrice, newQty, lostPriority));
            }
        };

        engine.apply(cmd, sink);
        commandsProcessed.incrementAndGet();

        long elapsed = System.nanoTime() - start;
        recordLatency(elapsed);

        if (publishSnapshots) {
            // Update snapshot for the mutated symbol immediately for small workloads, or throttle under heavy burst.
            long now = System.nanoTime();
            if (inputQueue.size() < 64 || (now - lastSnapshotUpdateNanos) > 10_000_000L) {
                publishSymbolSnapshot(symbol);
                lastSnapshotUpdateNanos = now;
            }
        }

        if (env.future != null) {
            env.future.complete(new CommandOutcome(accepted[0], outcomeSeq[0], outcomeOrderId[0], rejectReason[0], tradeCount[0]));
        }
    }

    private void emit(EngineEvent event) {
        if (!outputQueue.offer(event)) {
            outputBackpressureWaits.incrementAndGet();
            try {
                outputQueue.put(event);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void publishAllSnapshots() {
        Map<String, BookSnapshot> snaps = new LinkedHashMap<>();
        Map<String, List<OpenOrderView>> opens = new LinkedHashMap<>();
        for (String symbol : engine.symbols()) {
            snaps.put(symbol, engine.snapshot(symbol, snapshotDepth));
            opens.put(symbol, engine.openOrders(symbol));
        }
        latestSnapshots.set(Collections.unmodifiableMap(snaps));
        latestOpenOrders.set(Collections.unmodifiableMap(opens));
    }

    private void publishSymbolSnapshot(String symbol) {
        if (symbol == null || !engine.symbols().contains(symbol)) {
            return;
        }
        Map<String, BookSnapshot> currentSnaps = latestSnapshots.get();
        Map<String, BookSnapshot> nextSnaps = new HashMap<>(currentSnaps);
        nextSnaps.put(symbol, engine.snapshot(symbol, snapshotDepth));
        latestSnapshots.set(Collections.unmodifiableMap(nextSnaps));

        Map<String, List<OpenOrderView>> currentOpens = latestOpenOrders.get();
        Map<String, List<OpenOrderView>> nextOpens = new HashMap<>(currentOpens);
        nextOpens.put(symbol, engine.openOrders(symbol));
        latestOpenOrders.set(Collections.unmodifiableMap(nextOpens));
    }

    private void recordLatency(long nanos) {
        synchronized (latencySamples) {
            latencySamples[latencyWriteIdx] = nanos;
            latencyWriteIdx = (latencyWriteIdx + 1) % latencySamples.length;
            if (latencySampleCount < latencySamples.length) {
                latencySampleCount++;
            }
        }
    }

    private static long percentile(long[] sorted, double p) {
        int idx = Math.min(sorted.length - 1, Math.max(0, (int) Math.ceil(p * sorted.length) - 1));
        return sorted[idx];
    }

    @Override
    public void close() {
        running.set(false);
        if (matchingThread != null) {
            try {
                matchingThread.join(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (journal != null) {
            journal.close();
        }
    }

    private static final class NoOpSink implements EventSink {
        @Override
        public void accepted(long seq, long orderId) {}

        @Override
        public void rejected(long seq, long orderId, RejectReason reason) {}

        @Override
        public void trade(long seq, long makerId, long takerId, long price, long qty) {}

        @Override
        public void cancelled(long seq, long orderId, long remainingQty) {}
    }
}
