package dev.orderbook.engine.model;

public record PriceLevelView(long price, long totalQuantity, int orderCount) {
}
