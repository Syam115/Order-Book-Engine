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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchingEngineTest {
    private static final class RecordingSink implements EventSink {
        final List<String> events = new ArrayList<>();
        final List<Long> seqs = new ArrayList<>();

        private void recordSeq(long seq) {
            if (!seqs.isEmpty()) {
                assertTrue(seq > seqs.get(seqs.size() - 1), "Sequence must strictly increase");
            }
            seqs.add(seq);
        }

        @Override
        public void accepted(long seq, long orderId) {
            recordSeq(seq);
            events.add("ACCEPTED:" + orderId);
        }

        @Override
        public void rejected(long seq, long orderId, RejectReason reason) {
            recordSeq(seq);
            events.add("REJECTED:" + orderId + ":" + reason);
        }

        @Override
        public void trade(long seq, long makerId, long takerId, long price, long qty) {
            recordSeq(seq);
            events.add("TRADE:" + makerId + "<-" + takerId + "@" + price + "x" + qty);
        }

        @Override
        public void cancelled(long seq, long orderId, long remainingQty) {
            recordSeq(seq);
            events.add("CANCELLED:" + orderId + ":" + remainingQty);
        }

        @Override
        public void modified(long seq, long orderId, long newPrice, long newQty, boolean lostPriority) {
            recordSeq(seq);
            events.add("MODIFIED:" + orderId + "@" + newPrice + "x" + newQty + ":" + lostPriority);
        }
    }

    @Test
    void specWorkedExampleMatchesInPriceTimePriority() {
        DefaultMatchingEngine engine = new DefaultMatchingEngine("ABC", "XYZ", "INFY");
        RecordingSink sink = new RecordingSink();

        engine.submit(new NewOrder("A", "ABC", Side.SELL, OrderType.LIMIT, 101, 50), sink);
        engine.submit(new NewOrder("B", "ABC", Side.SELL, OrderType.LIMIT, 101, 30), sink);
        engine.submit(new NewOrder("C", "ABC", Side.SELL, OrderType.LIMIT, 102, 40), sink);
        engine.submit(new NewOrder("D", "ABC", Side.BUY, OrderType.LIMIT, 102, 100), sink);

        assertEquals(List.of(
                "ACCEPTED:1",
                "ACCEPTED:2",
                "ACCEPTED:3",
                "ACCEPTED:4",
                "TRADE:1<-4@101x50",
                "TRADE:2<-4@101x30",
                "TRADE:3<-4@102x20"
        ), sink.events);

        assertEquals(1, engine.book("ABC").orderCount());
        assertEquals(20, engine.book("ABC").bestOrder(Side.SELL).remainingQuantity);
        assertEquals(102, engine.book("ABC").bestAsk());
        assertEquals(0, engine.book("ABC").bestBid());
    }

    @Test
    void marketOrderCancelsUnfilledRemainder() {
        DefaultMatchingEngine engine = new DefaultMatchingEngine("ABC", "XYZ", "INFY");
        RecordingSink sink = new RecordingSink();

        engine.submit(new NewOrder("s1", "ABC", Side.SELL, OrderType.LIMIT, 105, 40), sink);
        engine.submit(new NewOrder("b1", "ABC", Side.BUY, OrderType.MARKET, 0, 100), sink);

        assertEquals(List.of(
                "ACCEPTED:1",
                "ACCEPTED:2",
                "TRADE:1<-2@105x40",
                "CANCELLED:2:60"
        ), sink.events);
        assertEquals(0, engine.book("ABC").orderCount());
    }

    @Test
    void modifyReducesQuantityKeepingPriorityOrMovesToBack() {
        DefaultMatchingEngine engine = new DefaultMatchingEngine("ABC", "XYZ", "INFY");
        RecordingSink sink = new RecordingSink();

        engine.submit(new NewOrder("s1", "ABC", Side.SELL, OrderType.LIMIT, 100, 50), sink);
        engine.submit(new NewOrder("s2", "ABC", Side.SELL, OrderType.LIMIT, 100, 50), sink);

        // Reduce qty on s1 -> keeps priority ahead of s2
        engine.modify(new ModifyOrder("ABC", 1, 100, 30), sink);
        assertEquals(1, engine.book("ABC").bestOrder(Side.SELL).orderId);

        // Increase qty on s1 -> moves behind s2
        engine.modify(new ModifyOrder("ABC", 1, 100, 40), sink);
        assertEquals(2, engine.book("ABC").bestOrder(Side.SELL).orderId);

        // Price change on s2 -> moves to new level and executes if crossing
        engine.submit(new NewOrder("b1", "ABC", Side.BUY, OrderType.LIMIT, 95, 25), sink);
        engine.modify(new ModifyOrder("ABC", 2, 95, 50), sink);
        assertTrue(sink.events.stream().anyMatch(e -> e.equals("TRADE:3<-2@95x25")));
    }

    @Test
    void rejectsInvalidInputsAndDuplicates() {
        DefaultMatchingEngine engine = new DefaultMatchingEngine("ABC", "XYZ", "INFY");
        RecordingSink sink = new RecordingSink();

        engine.submit(new NewOrder("bad-qty", "ABC", Side.BUY, OrderType.LIMIT, 100, 0), sink);
        engine.submit(new NewOrder("bad-price", "ABC", Side.BUY, OrderType.LIMIT, -5, 10), sink);
        engine.submit(new NewOrder("bad-sym", "NOPE", Side.BUY, OrderType.LIMIT, 100, 10), sink);
        engine.submit(new NewOrder("dup-1", "ABC", Side.BUY, OrderType.LIMIT, 100, 10), sink);
        engine.submit(new NewOrder("dup-1", "ABC", Side.BUY, OrderType.LIMIT, 100, 10), sink);
        engine.cancel(new CancelOrder("ABC", 999), sink);

        assertEquals(List.of(
                "REJECTED:0:INVALID_QUANTITY",
                "REJECTED:0:INVALID_PRICE",
                "REJECTED:0:UNKNOWN_SYMBOL",
                "ACCEPTED:1",
                "REJECTED:0:DUPLICATE_CLIENT_ORDER_ID",
                "REJECTED:999:UNKNOWN_ORDER"
        ), sink.events);
    }

    @Test
    void supportsIocAndFokOrders() {
        DefaultMatchingEngine engine = new DefaultMatchingEngine("ABC", "XYZ", "INFY");
        RecordingSink sink = new RecordingSink();

        engine.submit(new NewOrder("s1", "ABC", Side.SELL, OrderType.LIMIT, 100, 20), sink);
        engine.submit(new NewOrder("fok-fail", "ABC", Side.BUY, OrderType.FOK, 100, 50), sink);
        assertEquals(20, engine.book("ABC").bestOrder(Side.SELL).remainingQuantity);

        engine.submit(new NewOrder("ioc-part", "ABC", Side.BUY, OrderType.IOC, 100, 50), sink);
        assertEquals(0, engine.book("ABC").orderCount());
        assertTrue(sink.events.contains("REJECTED:2:INSUFFICIENT_LIQUIDITY"));
        assertTrue(sink.events.contains("TRADE:1<-3@100x20"));
        assertTrue(sink.events.contains("CANCELLED:3:30"));
    }
}
