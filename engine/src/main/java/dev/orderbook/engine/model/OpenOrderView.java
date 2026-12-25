package dev.orderbook.engine.model;

public record OpenOrderView(
        long orderId,
        String clientOrderId,
        String symbol,
        Side side,
        long price,
        long remainingQuantity) {
}
