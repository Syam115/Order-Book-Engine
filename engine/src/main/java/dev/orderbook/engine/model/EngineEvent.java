package dev.orderbook.engine.model;

public sealed interface EngineEvent permits
        EngineEvent.Accepted,
        EngineEvent.Rejected,
        EngineEvent.TradeExecuted,
        EngineEvent.Cancelled,
        EngineEvent.Modified {

    long seq();

    record Accepted(long seq, String symbol, long orderId, String clientOrderId, Side side, OrderType type, long price, long quantity) implements EngineEvent {}

    record Rejected(long seq, String symbol, long orderId, String clientOrderId, RejectReason reason) implements EngineEvent {}

    record TradeExecuted(long seq, long tradeId, String symbol, long makerOrderId, long takerOrderId, long price, long quantity) implements EngineEvent {}

    record Cancelled(long seq, String symbol, long orderId, long remainingQuantity) implements EngineEvent {}

    record Modified(long seq, String symbol, long orderId, long newPrice, long newQuantity, boolean lostPriority) implements EngineEvent {}
}
