package dev.orderbook.benchmarks;

import dev.orderbook.engine.book.TickArrayOrderBook;
import dev.orderbook.engine.matching.DefaultMatchingEngine;
import dev.orderbook.engine.matching.EventSink;
import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OrderType;
import dev.orderbook.engine.model.RejectReason;
import dev.orderbook.engine.model.Side;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.Random;
import java.util.concurrent.TimeUnit;

@State(Scope.Thread)
@BenchmarkMode({Mode.Throughput, Mode.SampleTime})
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 2, time = 1)
@Measurement(iterations = 3, time = 2)
@Fork(1)
public class MatchingEngineBenchmark {
    private static final EventSink NO_OP = new EventSink() {
        @Override public void accepted(long seq, long orderId) {}
        @Override public void rejected(long seq, long orderId, RejectReason reason) {}
        @Override public void trade(long seq, long makerId, long takerId, long price, long qty) {}
        @Override public void cancelled(long seq, long orderId, long remainingQty) {}
    };

    private DefaultMatchingEngine v1Engine;
    private TickArrayOrderBook v2Book;
    private String[] clientIds;
    private Side[] sides;
    private OrderType[] types;
    private long[] prices;
    private long[] qtys;
    private int[] opKind; // 0=new(60%), 1=cancel(35%), 2=market(5%)
    private int cursor;
    private int mask;
    private long v2OrderId;

    @Setup(Level.Iteration)
    public void setup() {
        int pregen = 1 << 16; // 65,536 deterministic commands
        mask = pregen - 1;
        clientIds = new String[pregen];
        sides = new Side[pregen];
        types = new OrderType[pregen];
        prices = new long[pregen];
        qtys = new long[pregen];
        opKind = new int[pregen];

        Random rng = new Random(7L);
        for (int i = 0; i < pregen; i++) {
            clientIds[i] = "bm-" + i;
            sides[i] = rng.nextBoolean() ? Side.BUY : Side.SELL;
            int r = rng.nextInt(100);
            if (r < 60) {
                opKind[i] = 0;
                types[i] = OrderType.LIMIT;
                prices[i] = sides[i] == Side.BUY ? 9950 + rng.nextInt(55) : 9995 + rng.nextInt(55);
            } else if (r < 95) {
                opKind[i] = 1;
                types[i] = OrderType.LIMIT;
                prices[i] = 10000;
            } else {
                opKind[i] = 2;
                types[i] = OrderType.MARKET;
                prices[i] = sides[i] == Side.BUY ? 10500 : 9500;
            }
            qtys[i] = 1 + rng.nextInt(50);
        }

        v1Engine = new DefaultMatchingEngine("ABC", "XYZ", "INFY");
        v2Book = new TickArrayOrderBook(9000, 11000);
        cursor = 0;
        v2OrderId = 1L;

        // Pre-seed resting liquidity so matches happen immediately.
        for (int i = 0; i < 500; i++) {
            Side s = (i % 2 == 0) ? Side.BUY : Side.SELL;
            long p = s == Side.BUY ? 9950 + (i % 45) : 10005 + (i % 45);
            v1Engine.submit(new NewOrder("seed-" + i, "ABC", s, OrderType.LIMIT, p, 50), NO_OP);
            v2Book.addResting(v2OrderId++, "seed-" + i, s, p, 50);
        }
    }

    @Benchmark
    public void v1TreeMapEngineMixed() {
        int i = (cursor++) & mask;
        if (opKind[i] == 1) {
            long last = v1Engine.lastOrderId();
            if (last > 10) {
                v1Engine.cancel(new CancelOrder("ABC", Math.max(1, last - (i & 255))), NO_OP);
                return;
            }
        }
        v1Engine.submit(new NewOrder(clientIds[i] + "-" + cursor, "ABC", sides[i], types[i], prices[i], qtys[i]), NO_OP);
    }

    @Benchmark
    public long v2TickArrayBookMixed() {
        int i = (cursor++) & mask;
        if (opKind[i] == 1 && v2OrderId > 20) {
            v2Book.removeResting(Math.max(1, v2OrderId - 1 - (i & 255)));
            return v2OrderId;
        }
        long id = v2OrderId++;
        long rem = v2Book.match(id, sides[i], prices[i], qtys[i]);
        if (rem > 0 && types[i] == OrderType.LIMIT) {
            v2Book.addResting(id, clientIds[i], sides[i], prices[i], rem);
        }
        return rem;
    }
}
