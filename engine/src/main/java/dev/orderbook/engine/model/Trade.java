package dev.orderbook.engine.model;

public record Trade(
        long seq,
        long tradeId,
        String symbol,
        long makerOrderId,
        long takerOrderId,
        long price,
        long quantity) {
}
