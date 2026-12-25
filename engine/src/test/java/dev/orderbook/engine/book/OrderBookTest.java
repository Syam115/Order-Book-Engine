package dev.orderbook.engine.book;

import dev.orderbook.engine.model.Side;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class OrderBookTest {
    @Test
    void keepsPricePriorityAndFifoWithinEachPrice() {
        OrderBook book = new OrderBook();
        book.addResting(1, "sell-1", Side.SELL, 101, 50);
        book.addResting(2, "sell-2", Side.SELL, 101, 30);
        book.addResting(3, "sell-3", Side.SELL, 102, 40);
        book.addResting(4, "buy-1", Side.BUY, 100, 10);
        book.addResting(5, "buy-2", Side.BUY, 99, 10);

        assertEquals(1, book.bestOrder(Side.SELL).orderId);
        assertEquals(4, book.bestOrder(Side.BUY).orderId);
        assertEquals(2, book.orderCountAt(Side.SELL, 101));
    }

    @Test
    void removesAnOrderInConstantTimeAndPromotesTheNextFifoOrder() {
        OrderBook book = new OrderBook();
        book.addResting(1, "sell-1", Side.SELL, 101, 50);
        book.addResting(2, "sell-2", Side.SELL, 101, 30);
        book.addResting(3, "sell-3", Side.SELL, 102, 40);

        Order removed = book.removeResting(1);

        assertEquals(1, removed.orderId);
        assertEquals(2, book.bestOrder(Side.SELL).orderId);
        assertEquals(2, book.orderCount());
        assertNull(book.removeResting(999));
    }
}
