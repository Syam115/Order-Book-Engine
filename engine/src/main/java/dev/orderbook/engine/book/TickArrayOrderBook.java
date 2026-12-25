package dev.orderbook.engine.book;

import dev.orderbook.engine.model.Side;

import java.util.HashMap;
import java.util.Map;

/**
 * Version 2 experimental OrderBook replacing TreeMap with flat tick-indexed arrays
 * over a fixed price range [minPrice, maxPrice]. Avoids O(log N) tree traversals
 * and Long boxing on the price ladder.
 */
public final class TickArrayOrderBook {
    private final long minPrice;
    private final long maxPrice;
    private final int size;
    private final PriceLevel[] bids;
    private final PriceLevel[] asks;
    private final Map<Long, Order> ordersById = new HashMap<>(4096);

    private int bestBidIdx = -1;
    private int bestAskIdx;

    public TickArrayOrderBook(long minPrice, long maxPrice) {
        if (maxPrice < minPrice) {
            throw new IllegalArgumentException("maxPrice must be >= minPrice");
        }
        this.minPrice = minPrice;
        this.maxPrice = maxPrice;
        this.size = (int) (maxPrice - minPrice + 1);
        this.bids = new PriceLevel[size];
        this.asks = new PriceLevel[size];
        this.bestAskIdx = size;
    }

    public boolean supportsPrice(long price) {
        return price >= minPrice && price <= maxPrice;
    }

    public Order addResting(long orderId, String clientOrderId, Side side, long price, long quantity) {
        int idx = index(price);
        Order order = new Order(orderId, clientOrderId, side, price, quantity);
        PriceLevel[] levels = (side == Side.BUY) ? bids : asks;
        PriceLevel level = levels[idx];
        if (level == null) {
            level = new PriceLevel();
            levels[idx] = level;
        }
        level.append(order);
        ordersById.put(orderId, order);
        if (side == Side.BUY) {
            if (idx > bestBidIdx) bestBidIdx = idx;
        } else {
            if (idx < bestAskIdx) bestAskIdx = idx;
        }
        return order;
    }

    public Order removeResting(long orderId) {
        Order order = ordersById.remove(orderId);
        if (order == null) {
            return null;
        }
        int idx = index(order.price);
        PriceLevel[] levels = (order.side == Side.BUY) ? bids : asks;
        PriceLevel level = levels[idx];
        level.remove(order);
        if (level.isEmpty()) {
            advanceBestIfEmpty(order.side, idx);
        }
        return order;
    }

    public long bestBid() {
        return bestBidIdx < 0 ? 0L : minPrice + bestBidIdx;
    }

    public long bestAsk() {
        return bestAskIdx >= size ? 0L : minPrice + bestAskIdx;
    }

    public long match(long takerId, Side takerSide, long limitPrice, long quantity) {
        long remaining = quantity;
        if (takerSide == Side.BUY) {
            int limitIdx = Math.min(size - 1, (int) (limitPrice - minPrice));
            while (remaining > 0 && bestAskIdx <= limitIdx && bestAskIdx < size) {
                PriceLevel level = asks[bestAskIdx];
                if (level == null || level.isEmpty()) {
                    bestAskIdx++;
                    continue;
                }
                Order maker = level.first();
                long fill = Math.min(remaining, maker.remainingQuantity);
                maker.remainingQuantity -= fill;
                level.reduceQuantity(fill);
                remaining -= fill;
                if (maker.remainingQuantity == 0) {
                    level.remove(maker);
                    ordersById.remove(maker.orderId);
                    if (level.isEmpty()) {
                        advanceBestIfEmpty(Side.SELL, bestAskIdx);
                    }
                }
            }
        } else {
            int limitIdx = Math.max(0, (int) (limitPrice - minPrice));
            while (remaining > 0 && bestBidIdx >= limitIdx && bestBidIdx >= 0) {
                PriceLevel level = bids[bestBidIdx];
                if (level == null || level.isEmpty()) {
                    bestBidIdx--;
                    continue;
                }
                Order maker = level.first();
                long fill = Math.min(remaining, maker.remainingQuantity);
                maker.remainingQuantity -= fill;
                level.reduceQuantity(fill);
                remaining -= fill;
                if (maker.remainingQuantity == 0) {
                    level.remove(maker);
                    ordersById.remove(maker.orderId);
                    if (level.isEmpty()) {
                        advanceBestIfEmpty(Side.BUY, bestBidIdx);
                    }
                }
            }
        }
        return remaining;
    }

    private void advanceBestIfEmpty(Side side, int idx) {
        if (side == Side.BUY && idx == bestBidIdx) {
            while (bestBidIdx >= 0 && (bids[bestBidIdx] == null || bids[bestBidIdx].isEmpty())) {
                bestBidIdx--;
            }
        } else if (side == Side.SELL && idx == bestAskIdx) {
            while (bestAskIdx < size && (asks[bestAskIdx] == null || asks[bestAskIdx].isEmpty())) {
                bestAskIdx++;
            }
        }
    }

    private int index(long price) {
        if (price < minPrice || price > maxPrice) {
            throw new IllegalArgumentException("price out of tick range: " + price);
        }
        return (int) (price - minPrice);
    }
}
