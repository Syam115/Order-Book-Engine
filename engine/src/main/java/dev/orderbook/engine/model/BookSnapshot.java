package dev.orderbook.engine.model;

import java.util.List;

public record BookSnapshot(
        long seq,
        String symbol,
        List<PriceLevelView> bids,
        List<PriceLevelView> asks,
        long bestBid,
        long bestAsk,
        long spread) {
}
