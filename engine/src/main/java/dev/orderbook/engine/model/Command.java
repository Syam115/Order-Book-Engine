package dev.orderbook.engine.model;

public sealed interface Command permits NewOrder, CancelOrder, ModifyOrder {
    String symbol();
}
