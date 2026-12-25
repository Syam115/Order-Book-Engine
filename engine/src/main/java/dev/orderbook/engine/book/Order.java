package dev.orderbook.engine.book;

import dev.orderbook.engine.model.Side;

public final class Order {
    public final long orderId;
    public final String clientOrderId;
    public final Side side;
    public long price;
    public long remainingQuantity;
    Order previous;
    Order next;

    public Order(long orderId, String clientOrderId, Side side, long price, long remainingQuantity) {
        this.orderId = orderId;
        this.clientOrderId = clientOrderId;
        this.side = side;
        this.price = price;
        this.remainingQuantity = remainingQuantity;
    }

    void reset(long orderId, String clientOrderId, Side side, long price, long remainingQuantity) {
        throw new UnsupportedOperationException("Immutable identity in v1 Order");
    }
}
