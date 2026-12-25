package dev.orderbook.engine.model;

public record CancelOrder(
        String symbol,
        long orderId) implements Command {
}
