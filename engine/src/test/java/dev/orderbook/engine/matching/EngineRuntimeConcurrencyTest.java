package dev.orderbook.engine.matching;

import dev.orderbook.engine.journal.CommandJournal;
import dev.orderbook.engine.model.BookSnapshot;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OrderType;
import dev.orderbook.engine.model.Side;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineRuntimeConcurrencyTest {
    @Test
    void handlesConcurrentSubmittersWithoutLostOrDuplicateOrders(@TempDir Path tempDir) throws Exception {
        Path journal = tempDir.resolve("runtime.journal");
        int threads = 8;
        int perThread = 200;

        try (EngineRuntime runtime = new EngineRuntime(
                List.of("ABC", "XYZ", "INFY"),
                4096,
                16384,
                journal,
                CommandJournal.Durability.BUFFERED,
                10)) {
            runtime.start();

            // Drain output queue continuously so backpressure never blocks the test.
            AtomicInteger drainedEvents = new AtomicInteger();
            Thread drainer = new Thread(() -> {
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        var ev = runtime.outputQueue().poll(10, TimeUnit.MILLISECONDS);
                        if (ev != null) {
                            drainedEvents.incrementAndGet();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            drainer.setDaemon(true);
            drainer.start();

            ExecutorService pool = Executors.newFixedThreadPool(threads);
            CountDownLatch startLatch = new CountDownLatch(1);
            List<CompletableFuture<EngineRuntime.CommandOutcome>> futures = new ArrayList<>();

            for (int t = 0; t < threads; t++) {
                final int tid = t;
                pool.submit(() -> {
                    try {
                        startLatch.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    for (int i = 0; i < perThread; i++) {
                        String cid = "t" + tid + "-o" + i;
                        Side side = (i % 2 == 0) ? Side.BUY : Side.SELL;
                        long price = side == Side.BUY ? 9900 + (i % 10) : 9910 + (i % 10);
                        NewOrder order = new NewOrder(cid, "ABC", side, OrderType.LIMIT, price, 10);
                        synchronized (futures) {
                            futures.add(runtime.submit(order));
                        }
                    }
                });
            }

            startLatch.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));

            int acceptedCount = 0;
            for (CompletableFuture<EngineRuntime.CommandOutcome> f : futures) {
                EngineRuntime.CommandOutcome outcome = f.get(10, TimeUnit.SECONDS);
                if (outcome.accepted()) {
                    acceptedCount++;
                }
            }
            assertEquals(threads * perThread, acceptedCount);
            assertEquals(threads * perThread, runtime.stats().commandsProcessed());

            BookSnapshot snap = runtime.latestSnapshot("ABC");
            assertNotNull(snap);
            assertTrue(snap.bestBid() < snap.bestAsk() || snap.bestBid() == 0 || snap.bestAsk() == 0);
            drainer.interrupt();
        }
    }
}
