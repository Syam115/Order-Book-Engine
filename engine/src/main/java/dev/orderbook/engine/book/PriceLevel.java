package dev.orderbook.engine.book;

public final class PriceLevel {
    private Order head;
    private Order tail;
    private int orderCount;
    private long totalQuantity;

    public void append(Order order) {
        if (order.previous != null || order.next != null || order == head) {
            throw new IllegalArgumentException("order is already linked");
        }

        order.previous = tail;
        if (tail == null) {
            head = order;
        } else {
            tail.next = order;
        }
        tail = order;
        orderCount++;
        totalQuantity += order.remainingQuantity;
    }

    public void remove(Order order) {
        if (order == head) {
            head = order.next;
        } else if (order.previous != null) {
            order.previous.next = order.next;
        } else {
            throw new IllegalArgumentException("order does not belong to this price level");
        }

        if (order == tail) {
            tail = order.previous;
        } else if (order.next != null) {
            order.next.previous = order.previous;
        }
        order.previous = null;
        order.next = null;
        orderCount--;
        totalQuantity -= order.remainingQuantity;
    }

    public void reduceQuantity(long delta) {
        totalQuantity -= delta;
    }

    public Order first() {
        return head;
    }

    public Order next(Order order) {
        return order.next;
    }

    public boolean isEmpty() {
        return head == null;
    }

    public int orderCount() {
        return orderCount;
    }

    public long totalQuantity() {
        return totalQuantity;
    }
}
