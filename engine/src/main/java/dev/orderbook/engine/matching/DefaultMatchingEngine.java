package dev.orderbook.engine.matching;

import dev.orderbook.engine.book.Order;
import dev.orderbook.engine.book.OrderBook;
import dev.orderbook.engine.book.PriceLevel;
import dev.orderbook.engine.model.BookSnapshot;
import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.Command;
import dev.orderbook.engine.model.ModifyOrder;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OpenOrderView;
import dev.orderbook.engine.model.OrderType;
import dev.orderbook.engine.model.RejectReason;
import dev.orderbook.engine.model.Side;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic, single-threaded matching engine supporting multiple symbols with
 * strict price-time priority, integer minor-unit prices, and zero external I/O.
 */
public final class DefaultMatchingEngine implements MatchingEngine {
    private final Map<String, OrderBook> books = new LinkedHashMap<>();
    private final Set<String> seenClientOrderIds = new HashSet<>();
    private final Map<Long, String> orderSymbolIndex = new HashMap<>();
    private long nextSeq = 1L;
    private long nextOrderId = 1L;
    private long nextTradeId = 1L;

    public DefaultMatchingEngine(Collection<String> symbols) {
        if (symbols == null || symbols.isEmpty()) {
            throw new IllegalArgumentException("At least one symbol is required");
        }
        for (String symbol : symbols) {
            if (symbol == null || symbol.isBlank()) {
                throw new IllegalArgumentException("Symbol must not be blank");
            }
            books.put(symbol, new OrderBook(symbol));
        }
    }

    public DefaultMatchingEngine(String... symbols) {
        this(List.of(symbols));
    }

    public Set<String> symbols() {
        return Collections.unmodifiableSet(books.keySet());
    }

    public long lastSeq() {
        return nextSeq - 1;
    }

    public long lastOrderId() {
        return nextOrderId - 1;
    }

    public long lastTradeId() {
        return nextTradeId - 1;
    }

    public long allocateNextTradeId() {
        return nextTradeId++;
    }

    public String symbolOfOrder(long orderId) {
        return orderSymbolIndex.get(orderId);
    }

    public void apply(Command command, EventSink out) {
        if (command instanceof NewOrder n) {
            submit(n, out);
        } else if (command instanceof CancelOrder c) {
            cancel(c, out);
        } else if (command instanceof ModifyOrder m) {
            modify(m, out);
        }
    }

    @Override
    public void submit(NewOrder command, EventSink out) {
        long seq = nextSeq++;
        RejectReason rejection = validateNewOrder(command);
        if (rejection != null) {
            out.rejected(seq, 0L, rejection);
            return;
        }

        OrderBook book = books.get(command.symbol());
        long orderId = nextOrderId++;
        seenClientOrderIds.add(command.clientOrderId());

        if (command.type() == OrderType.FOK) {
            long available = book.availableLiquidity(command.side(), command.price());
            if (available < command.quantity()) {
                out.rejected(seq, orderId, RejectReason.INSUFFICIENT_LIQUIDITY);
                return;
            }
        }

        out.accepted(seq, orderId);

        long remaining = match(book, orderId, command.side(), command.type(), command.price(), command.quantity(), out);

        if (remaining > 0) {
            if (command.type() == OrderType.LIMIT) {
                book.addResting(orderId, command.clientOrderId(), command.side(), command.price(), remaining);
                orderSymbolIndex.put(orderId, command.symbol());
            } else {
                // MARKET and IOC cancel any unfilled remainder.
                long cancelSeq = nextSeq++;
                out.cancelled(cancelSeq, orderId, remaining);
            }
        }
    }

    @Override
    public void cancel(CancelOrder command, EventSink out) {
        long seq = nextSeq++;
        OrderBook book = resolveBook(command.symbol(), command.orderId());
        if (book == null) {
            out.rejected(seq, command.orderId(), RejectReason.UNKNOWN_ORDER);
            return;
        }

        Order removed = book.removeResting(command.orderId());
        if (removed == null) {
            out.rejected(seq, command.orderId(), RejectReason.UNKNOWN_ORDER);
            return;
        }
        orderSymbolIndex.remove(command.orderId());
        out.cancelled(seq, removed.orderId, removed.remainingQuantity);
    }

    @Override
    public void modify(ModifyOrder command, EventSink out) {
        long seq = nextSeq++;
        if (command.newQuantity() <= 0) {
            out.rejected(seq, command.orderId(), RejectReason.INVALID_QUANTITY);
            return;
        }
        if (command.newPrice() <= 0) {
            out.rejected(seq, command.orderId(), RejectReason.INVALID_PRICE);
            return;
        }

        OrderBook book = resolveBook(command.symbol(), command.orderId());
        if (book == null) {
            out.rejected(seq, command.orderId(), RejectReason.UNKNOWN_ORDER);
            return;
        }

        Order order = book.getOrder(command.orderId());
        if (order == null) {
            out.rejected(seq, command.orderId(), RejectReason.UNKNOWN_ORDER);
            return;
        }

        boolean priceChanged = command.newPrice() != order.price;
        boolean quantityIncreased = command.newQuantity() > order.remainingQuantity;

        if (!priceChanged && !quantityIncreased) {
            // Quantity reduction at the same price preserves FIFO time priority.
            book.reduceRestingQuantity(order, command.newQuantity());
            out.modified(seq, order.orderId, order.price, order.remainingQuantity, false);
            return;
        }

        // Price change or quantity increase loses time priority: unlink and re-match/re-queue.
        String clientOrderId = order.clientOrderId;
        Side side = order.side;
        book.removeResting(order.orderId);

        out.modified(seq, command.orderId(), command.newPrice(), command.newQuantity(), true);

        long remaining = match(book, command.orderId(), side, OrderType.LIMIT, command.newPrice(), command.newQuantity(), out);
        if (remaining > 0) {
            book.addResting(command.orderId(), clientOrderId, side, command.newPrice(), remaining);
        } else {
            orderSymbolIndex.remove(command.orderId());
        }
    }

    public BookSnapshot snapshot(String symbol, int depth) {
        OrderBook book = books.get(symbol);
        if (book == null) {
            return null;
        }
        return book.snapshot(lastSeq(), depth);
    }

    public List<OpenOrderView> openOrders(String symbol) {
        OrderBook book = books.get(symbol);
        if (book == null) {
            return List.of();
        }
        return book.openOrders();
    }

    public OrderBook book(String symbol) {
        return books.get(symbol);
    }

    public void checkInvariants() {
        for (OrderBook book : books.values()) {
            book.checkInvariants();
        }
    }

    public String canonicalState() {
        StringBuilder sb = new StringBuilder();
        for (OrderBook book : books.values()) {
            sb.append(book.canonicalState()).append('\n');
        }
        return sb.toString();
    }

    private long match(
            OrderBook book,
            long takerOrderId,
            Side takerSide,
            OrderType type,
            long limitPrice,
            long quantity,
            EventSink out) {
        long remaining = quantity;
        boolean checkPrice = (type != OrderType.MARKET);

        while (remaining > 0) {
            Map.Entry<Long, PriceLevel> bestEntry = book.bestOppositeLevel(takerSide);
            if (bestEntry == null) {
                break;
            }
            long restingPrice = bestEntry.getKey();
            if (checkPrice && !OrderBook.isPriceAcceptable(takerSide, limitPrice, restingPrice)) {
                break;
            }

            PriceLevel level = bestEntry.getValue();
            Order maker = level.first();
            long fillQty = Math.min(remaining, maker.remainingQuantity);
            long makerId = maker.orderId;

            book.consumeFromLevel(level, maker, fillQty);
            if (maker.remainingQuantity == 0) {
                orderSymbolIndex.remove(makerId);
            }
            remaining -= fillQty;

            long tradeSeq = nextSeq++;
            out.trade(tradeSeq, makerId, takerOrderId, restingPrice, fillQty);
        }

        return remaining;
    }

    private RejectReason validateNewOrder(NewOrder command) {
        if (command == null) {
            return RejectReason.INVALID_ORDER_TYPE;
        }
        if (command.clientOrderId() == null || command.clientOrderId().isBlank()) {
            return RejectReason.BLANK_CLIENT_ORDER_ID;
        }
        if (command.symbol() == null || !books.containsKey(command.symbol())) {
            return RejectReason.UNKNOWN_SYMBOL;
        }
        if (command.side() == null) {
            return RejectReason.INVALID_SIDE;
        }
        if (command.type() == null) {
            return RejectReason.INVALID_ORDER_TYPE;
        }
        if (command.quantity() <= 0) {
            return RejectReason.INVALID_QUANTITY;
        }
        if (command.type() != OrderType.MARKET && command.price() <= 0) {
            return RejectReason.INVALID_PRICE;
        }
        if (seenClientOrderIds.contains(command.clientOrderId())) {
            return RejectReason.DUPLICATE_CLIENT_ORDER_ID;
        }
        return null;
    }

    private OrderBook resolveBook(String symbol, long orderId) {
        if (symbol != null && !symbol.isBlank()) {
            return books.get(symbol);
        }
        String indexed = orderSymbolIndex.get(orderId);
        return indexed == null ? null : books.get(indexed);
    }
}
