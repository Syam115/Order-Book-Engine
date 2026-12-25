package dev.orderbook.engine.model;

/**
 * Command to place a new order. Validation of business rules (positive price/quantity,
 * known symbol, duplicate clientOrderId) happens inside the matching engine so bad
 * commands produce explicit rejection events instead of throwing across threads.
 */
public record NewOrder(
        String clientOrderId,
        String symbol,
        Side side,
        OrderType type,
        long price,
        long quantity) implements Command {
}
