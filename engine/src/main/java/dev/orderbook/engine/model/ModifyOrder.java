package dev.orderbook.engine.model;

public record ModifyOrder(
        String symbol,
        long orderId,
        long newPrice,
        long newQuantity) implements Command {
}
