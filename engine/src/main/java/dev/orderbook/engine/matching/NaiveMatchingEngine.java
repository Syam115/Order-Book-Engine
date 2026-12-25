package dev.orderbook.engine.matching;

import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.ModifyOrder;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OrderType;
import dev.orderbook.engine.model.RejectReason;
import dev.orderbook.engine.model.Side;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Slow, obviously correct reference engine backed by plain ArrayLists and linear scans.
 * Used exclusively in differential tests to verify DefaultMatchingEngine produces
 * identical trades and final resting books on randomized command streams.
 */
public final class NaiveMatchingEngine implements MatchingEngine {
    private static final class SimpleOrder {
        final long orderId;
        final String symbol;
        final Side side;
        long price;
        long qty;
        long arrivalSeq;

        SimpleOrder(long orderId, String symbol, Side side, long price, long qty, long arrivalSeq) {
            this.orderId = orderId;
            this.symbol = symbol;
            this.side = side;
            this.price = price;
            this.qty = qty;
            this.arrivalSeq = arrivalSeq;
        }
    }

    private final Map<String, List<SimpleOrder>> books = new LinkedHashMap<>();
    private final Set<String> seenClientIds = new HashSet<>();
    private long nextSeq = 1L;
    private long nextOrderId = 1L;
    private long nextArrival = 1L;

    public NaiveMatchingEngine(Collection<String> symbols) {
        for (String s : symbols) {
            books.put(s, new ArrayList<>());
        }
    }

    @Override
    public void submit(NewOrder cmd, EventSink out) {
        long seq = nextSeq++;
        if (cmd.clientOrderId() == null || cmd.clientOrderId().isBlank()) {
            out.rejected(seq, 0L, RejectReason.BLANK_CLIENT_ORDER_ID);
            return;
        }
        if (cmd.symbol() == null || !books.containsKey(cmd.symbol())) {
            out.rejected(seq, 0L, RejectReason.UNKNOWN_SYMBOL);
            return;
        }
        if (cmd.side() == null) {
            out.rejected(seq, 0L, RejectReason.INVALID_SIDE);
            return;
        }
        if (cmd.type() == null) {
            out.rejected(seq, 0L, RejectReason.INVALID_ORDER_TYPE);
            return;
        }
        if (cmd.quantity() <= 0) {
            out.rejected(seq, 0L, RejectReason.INVALID_QUANTITY);
            return;
        }
        if (cmd.type() != OrderType.MARKET && cmd.price() <= 0) {
            out.rejected(seq, 0L, RejectReason.INVALID_PRICE);
            return;
        }
        if (seenClientIds.contains(cmd.clientOrderId())) {
            out.rejected(seq, 0L, RejectReason.DUPLICATE_CLIENT_ORDER_ID);
            return;
        }

        List<SimpleOrder> book = books.get(cmd.symbol());
        long orderId = nextOrderId++;
        seenClientIds.add(cmd.clientOrderId());

        if (cmd.type() == OrderType.FOK) {
            long avail = book.stream()
                    .filter(o -> o.side != cmd.side())
                    .filter(o -> cmd.side() == Side.BUY ? o.price <= cmd.price() : o.price >= cmd.price())
                    .mapToLong(o -> o.qty)
                    .sum();
            if (avail < cmd.quantity()) {
                out.rejected(seq, orderId, RejectReason.INSUFFICIENT_LIQUIDITY);
                return;
            }
        }

        out.accepted(seq, orderId);

        long remaining = matchNaive(book, orderId, cmd.side(), cmd.type(), cmd.price(), cmd.quantity(), out);
        if (remaining > 0) {
            if (cmd.type() == OrderType.LIMIT) {
                book.add(new SimpleOrder(orderId, cmd.symbol(), cmd.side(), cmd.price(), remaining, nextArrival++));
            } else {
                out.cancelled(nextSeq++, orderId, remaining);
            }
        }
    }

    @Override
    public void cancel(CancelOrder cmd, EventSink out) {
        long seq = nextSeq++;
        SimpleOrder found = find(cmd.symbol(), cmd.orderId());
        if (found == null) {
            out.rejected(seq, cmd.orderId(), RejectReason.UNKNOWN_ORDER);
            return;
        }
        books.get(found.symbol).remove(found);
        out.cancelled(seq, found.orderId, found.qty);
    }

    @Override
    public void modify(ModifyOrder cmd, EventSink out) {
        long seq = nextSeq++;
        if (cmd.newQuantity() <= 0) {
            out.rejected(seq, cmd.orderId(), RejectReason.INVALID_QUANTITY);
            return;
        }
        if (cmd.newPrice() <= 0) {
            out.rejected(seq, cmd.orderId(), RejectReason.INVALID_PRICE);
            return;
        }
        SimpleOrder found = find(cmd.symbol(), cmd.orderId());
        if (found == null) {
            out.rejected(seq, cmd.orderId(), RejectReason.UNKNOWN_ORDER);
            return;
        }
        boolean lost = (cmd.newPrice() != found.price) || (cmd.newQuantity() > found.qty);
        if (!lost) {
            found.qty = cmd.newQuantity();
            out.modified(seq, found.orderId, found.price, found.qty, false);
            return;
        }
        books.get(found.symbol).remove(found);
        out.modified(seq, found.orderId, cmd.newPrice(), cmd.newQuantity(), true);
        long remaining = matchNaive(books.get(found.symbol), found.orderId, found.side, OrderType.LIMIT, cmd.newPrice(), cmd.newQuantity(), out);
        if (remaining > 0) {
            books.get(found.symbol).add(new SimpleOrder(found.orderId, found.symbol, found.side, cmd.newPrice(), remaining, nextArrival++));
        }
    }

    public String canonicalState() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, List<SimpleOrder>> e : books.entrySet()) {
            sb.append(e.getKey()).append("|B:");
            appendSide(e.getValue(), Side.BUY, sb);
            sb.append("|A:");
            appendSide(e.getValue(), Side.SELL, sb);
            sb.append('\n');
        }
        return sb.toString();
    }

    private long matchNaive(List<SimpleOrder> book, long takerId, Side side, OrderType type, long limitPrice, long qty, EventSink out) {
        long remaining = qty;
        while (remaining > 0) {
            SimpleOrder best = book.stream()
                    .filter(o -> o.side != side)
                    .filter(o -> type == OrderType.MARKET || (side == Side.BUY ? o.price <= limitPrice : o.price >= limitPrice))
                    .min(side == Side.BUY
                            ? Comparator.comparingLong((SimpleOrder o) -> o.price).thenComparingLong(o -> o.arrivalSeq)
                            : Comparator.comparingLong((SimpleOrder o) -> -o.price).thenComparingLong(o -> o.arrivalSeq))
                    .orElse(null);
            if (best == null) {
                break;
            }
            long fill = Math.min(remaining, best.qty);
            best.qty -= fill;
            remaining -= fill;
            if (best.qty == 0) {
                book.remove(best);
            }
            out.trade(nextSeq++, best.orderId, takerId, best.price, fill);
        }
        return remaining;
    }

    private SimpleOrder find(String symbol, long orderId) {
        if (symbol != null && !symbol.isBlank()) {
            List<SimpleOrder> list = books.get(symbol);
            if (list == null) return null;
            for (SimpleOrder o : list) {
                if (o.orderId == orderId) return o;
            }
            return null;
        }
        for (List<SimpleOrder> list : books.values()) {
            for (SimpleOrder o : list) {
                if (o.orderId == orderId) return o;
            }
        }
        return null;
    }

    private void appendSide(List<SimpleOrder> all, Side side, StringBuilder sb) {
        Comparator<SimpleOrder> cmp = side == Side.BUY
                ? Comparator.comparingLong((SimpleOrder o) -> -o.price).thenComparingLong(o -> o.arrivalSeq)
                : Comparator.comparingLong((SimpleOrder o) -> o.price).thenComparingLong(o -> o.arrivalSeq);
        List<SimpleOrder> filtered = all.stream().filter(o -> o.side == side).sorted(cmp).toList();
        int i = 0;
        while (i < filtered.size()) {
            long price = filtered.get(i).price;
            sb.append(price).append('[');
            while (i < filtered.size() && filtered.get(i).price == price) {
                SimpleOrder o = filtered.get(i++);
                sb.append(o.orderId).append('=').append(o.qty).append(',');
            }
            sb.append(']');
        }
    }
}
