package dev.orderbook.engine.matching;

import dev.orderbook.engine.model.RejectReason;

public interface EventSink {
    void accepted(long seq, long orderId);

    void rejected(long seq, long orderId, RejectReason reason);

    void trade(long seq, long makerId, long takerId, long price, long qty);

    void cancelled(long seq, long orderId, long remainingQty);

    default void modified(long seq, long orderId, long newPrice, long newQty, boolean lostPriority) {
    }
}
