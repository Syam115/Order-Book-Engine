package dev.orderbook.engine.book;

import dev.orderbook.engine.model.BookSnapshot;
import dev.orderbook.engine.model.OpenOrderView;
import dev.orderbook.engine.model.PriceLevelView;
import dev.orderbook.engine.model.Side;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Version 1 OrderBook backed by TreeMap price ladders, intrusive doubly linked
 * PriceLevel queues for O(1) FIFO append/unlink, and a HashMap order-ID index.
 */
public final class OrderBook {
    private final String symbol;
    private final NavigableMap<Long, PriceLevel> bids = new TreeMap<>(Comparator.reverseOrder());
    private final NavigableMap<Long, PriceLevel> asks = new TreeMap<>();
    private final Map<Long, Order> ordersById = new HashMap<>();

    public OrderBook() {
        this("DEFAULT");
    }

    public OrderBook(String symbol) {
        this.symbol = symbol;
    }

    public String symbol() {
        return symbol;
    }

    public Order addResting(long orderId, String clientOrderId, Side side, long price, long quantity) {
        if (ordersById.containsKey(orderId)) {
            throw new IllegalArgumentException("duplicate order ID: " + orderId);
        }

        Order order = new Order(orderId, clientOrderId, side, price, quantity);
        NavigableMap<Long, PriceLevel> sideLevels = levels(side);
        sideLevels.computeIfAbsent(price, ignored -> new PriceLevel()).append(order);
        ordersById.put(orderId, order);
        return order;
    }

    public Order removeResting(long orderId) {
        Order order = ordersById.remove(orderId);
        if (order == null) {
            return null;
        }
        unlink(order);
        return order;
    }

    public Order getOrder(long orderId) {
        return ordersById.get(orderId);
    }

    public void reduceRestingQuantity(Order order, long newQuantity) {
        long delta = order.remainingQuantity - newQuantity;
        PriceLevel level = levels(order.side).get(order.price);
        order.remainingQuantity = newQuantity;
        level.reduceQuantity(delta);
    }

    public void moveToBack(Order order, long newPrice, long newQuantity) {
        unlink(order);
        order.price = newPrice;
        order.remainingQuantity = newQuantity;
        levels(order.side).computeIfAbsent(newPrice, ignored -> new PriceLevel()).append(order);
    }

    public void consumeFromLevel(PriceLevel level, Order maker, long fillQty) {
        maker.remainingQuantity -= fillQty;
        level.reduceQuantity(fillQty);
        if (maker.remainingQuantity == 0) {
            level.remove(maker);
            ordersById.remove(maker.orderId);
            if (level.isEmpty()) {
                levels(maker.side).remove(maker.price);
            }
        }
    }

    public Map.Entry<Long, PriceLevel> bestOppositeLevel(Side takerSide) {
        NavigableMap<Long, PriceLevel> opposite = oppositeLevels(takerSide);
        return opposite.isEmpty() ? null : opposite.firstEntry();
    }

    public long availableLiquidity(Side takerSide, long limitPrice) {
        long available = 0;
        for (Map.Entry<Long, PriceLevel> entry : oppositeLevels(takerSide).entrySet()) {
            long levelPrice = entry.getKey();
            if (!isPriceAcceptable(takerSide, limitPrice, levelPrice)) {
                break;
            }
            available += entry.getValue().totalQuantity();
        }
        return available;
    }

    public static boolean isPriceAcceptable(Side takerSide, long limitPrice, long restingPrice) {
        return takerSide == Side.BUY ? restingPrice <= limitPrice : restingPrice >= limitPrice;
    }

    public Order bestOrder(Side side) {
        NavigableMap<Long, PriceLevel> sideLevels = levels(side);
        return sideLevels.isEmpty() ? null : sideLevels.firstEntry().getValue().first();
    }

    public long bestBid() {
        return bids.isEmpty() ? 0 : bids.firstKey();
    }

    public long bestAsk() {
        return asks.isEmpty() ? 0 : asks.firstKey();
    }

    public long orderCountAt(Side side, long price) {
        PriceLevel level = levels(side).get(price);
        return level == null ? 0 : level.orderCount();
    }

    public int orderCount() {
        return ordersById.size();
    }

    public BookSnapshot snapshot(long seq, int depth) {
        List<PriceLevelView> bidViews = extractLevels(bids, depth);
        List<PriceLevelView> askViews = extractLevels(asks, depth);
        long bestBid = bidViews.isEmpty() ? 0 : bidViews.get(0).price();
        long bestAsk = askViews.isEmpty() ? 0 : askViews.get(0).price();
        long spread = (bestBid > 0 && bestAsk > 0) ? bestAsk - bestBid : 0;
        return new BookSnapshot(seq, symbol, bidViews, askViews, bestBid, bestAsk, spread);
    }

    public List<OpenOrderView> openOrders() {
        List<OpenOrderView> views = new ArrayList<>(ordersById.size());
        collectOpenOrders(bids, views);
        collectOpenOrders(asks, views);
        return views;
    }

    public void checkInvariants() {
        long bestBid = bestBid();
        long bestAsk = bestAsk();
        if (bestBid > 0 && bestAsk > 0 && bestBid >= bestAsk) {
            throw new IllegalStateException("Crossed book on " + symbol + ": bid=" + bestBid + " ask=" + bestAsk);
        }
        int counted = 0;
        counted += verifySide(bids, Side.BUY);
        counted += verifySide(asks, Side.SELL);
        if (counted != ordersById.size()) {
            throw new IllegalStateException("Order count mismatch: levels=" + counted + " map=" + ordersById.size());
        }
    }

    /**
     * Canonical deterministic string representation of resting book state (price-time ordered),
     * used to prove exact equivalence after journal replay or differential testing.
     */
    public String canonicalState() {
        StringBuilder sb = new StringBuilder();
        sb.append(symbol).append("|B:");
        appendSideState(bids, sb);
        sb.append("|A:");
        appendSideState(asks, sb);
        return sb.toString();
    }

    private void unlink(Order order) {
        NavigableMap<Long, PriceLevel> sideLevels = levels(order.side);
        PriceLevel level = sideLevels.get(order.price);
        level.remove(order);
        if (level.isEmpty()) {
            sideLevels.remove(order.price);
        }
    }

    private List<PriceLevelView> extractLevels(NavigableMap<Long, PriceLevel> sideLevels, int depth) {
        int cap = Math.min(depth, sideLevels.size());
        List<PriceLevelView> result = new ArrayList<>(cap);
        int i = 0;
        for (Map.Entry<Long, PriceLevel> entry : sideLevels.entrySet()) {
            if (i++ >= depth) {
                break;
            }
            PriceLevel lvl = entry.getValue();
            result.add(new PriceLevelView(entry.getKey(), lvl.totalQuantity(), lvl.orderCount()));
        }
        return result;
    }

    private void collectOpenOrders(NavigableMap<Long, PriceLevel> sideLevels, List<OpenOrderView> out) {
        for (PriceLevel level : sideLevels.values()) {
            for (Order o = level.first(); o != null; o = o.next) {
                out.add(new OpenOrderView(o.orderId, o.clientOrderId, symbol, o.side, o.price, o.remainingQuantity));
            }
        }
    }

    private int verifySide(NavigableMap<Long, PriceLevel> sideLevels, Side side) {
        int counted = 0;
        for (Map.Entry<Long, PriceLevel> entry : sideLevels.entrySet()) {
            PriceLevel lvl = entry.getValue();
            if (lvl.isEmpty()) {
                throw new IllegalStateException("Empty level left in book at price " + entry.getKey());
            }
            long sumQty = 0;
            int count = 0;
            for (Order o = lvl.first(); o != null; o = o.next) {
                if (o.side != side) {
                    throw new IllegalStateException("Wrong side order in level");
                }
                if (o.price != entry.getKey()) {
                    throw new IllegalStateException("Wrong price order in level");
                }
                if (o.remainingQuantity <= 0) {
                    throw new IllegalStateException("Non-positive resting quantity: " + o.remainingQuantity);
                }
                if (ordersById.get(o.orderId) != o) {
                    throw new IllegalStateException("Order missing from index: " + o.orderId);
                }
                sumQty += o.remainingQuantity;
                count++;
                counted++;
            }
            if (sumQty != lvl.totalQuantity() || count != lvl.orderCount()) {
                throw new IllegalStateException("PriceLevel aggregate mismatch at price " + entry.getKey());
            }
        }
        return counted;
    }

    private void appendSideState(NavigableMap<Long, PriceLevel> sideLevels, StringBuilder sb) {
        for (Map.Entry<Long, PriceLevel> entry : sideLevels.entrySet()) {
            sb.append(entry.getKey()).append('[');
            for (Order o = entry.getValue().first(); o != null; o = o.next) {
                sb.append(o.orderId).append('=').append(o.remainingQuantity).append(',');
            }
            sb.append(']');
        }
    }

    private NavigableMap<Long, PriceLevel> levels(Side side) {
        return side == Side.BUY ? bids : asks;
    }

    private NavigableMap<Long, PriceLevel> oppositeLevels(Side side) {
        return side == Side.BUY ? asks : bids;
    }
}
