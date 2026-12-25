package dev.orderbook.engine.matching;

import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.ModifyOrder;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OrderType;
import dev.orderbook.engine.model.RejectReason;
import dev.orderbook.engine.model.Side;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DifferentialAndInvariantTest {
    private static final class TradeCollector implements EventSink {
        final List<String> trades = new ArrayList<>();

        @Override
        public void accepted(long seq, long orderId) {}

        @Override
        public void rejected(long seq, long orderId, RejectReason reason) {}

        @Override
        public void trade(long seq, long makerId, long takerId, long price, long qty) {
            trades.add(makerId + "<-" + takerId + "@" + price + "x" + qty);
        }

        @Override
        public void cancelled(long seq, long orderId, long remainingQty) {}
    }

    @Test
    void matchesNaiveReferenceEngineAndHoldsInvariantsOnRandomStream() {
        List<String> symbols = List.of("ABC", "XYZ", "INFY");
        DefaultMatchingEngine fast = new DefaultMatchingEngine(symbols);
        NaiveMatchingEngine naive = new NaiveMatchingEngine(symbols);
        TradeCollector fastTrades = new TradeCollector();
        TradeCollector naiveTrades = new TradeCollector();

        Random rng = new Random(42L);
        long cid = 1L;
        for (int i = 0; i < 5_000; i++) {
            String sym = symbols.get(rng.nextInt(symbols.size()));
            int roll = rng.nextInt(100);
            if (roll < 60) {
                Side side = rng.nextBoolean() ? Side.BUY : Side.SELL;
                OrderType type = (roll < 5) ? OrderType.MARKET : (roll < 8 ? OrderType.IOC : (roll < 10 ? OrderType.FOK : OrderType.LIMIT));
                long price = type == OrderType.MARKET ? 0 : 95 + rng.nextInt(12);
                long qty = 1 + rng.nextInt(50);
                NewOrder cmd = new NewOrder("o-" + (cid++), sym, side, type, price, qty);
                fast.submit(cmd, fastTrades);
                naive.submit(cmd, naiveTrades);
            } else if (roll < 85 && fast.lastOrderId() > 0) {
                long orderId = 1 + rng.nextInt((int) fast.lastOrderId());
                CancelOrder cmd = new CancelOrder(sym, orderId);
                fast.cancel(cmd, fastTrades);
                naive.cancel(cmd, naiveTrades);
            } else if (fast.lastOrderId() > 0) {
                long orderId = 1 + rng.nextInt((int) fast.lastOrderId());
                long newPrice = 95 + rng.nextInt(12);
                long newQty = 1 + rng.nextInt(50);
                ModifyOrder cmd = new ModifyOrder(sym, orderId, newPrice, newQty);
                fast.modify(cmd, fastTrades);
                naive.modify(cmd, naiveTrades);
            }
            if (i % 50 == 0) {
                fast.checkInvariants();
            }
        }

        fast.checkInvariants();
        assertEquals(naiveTrades.trades, fastTrades.trades);
        assertEquals(naive.canonicalState(), fast.canonicalState());
    }
}
