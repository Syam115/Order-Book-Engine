# 01 — Core Data Structures

## Files to Read
- `engine/src/main/java/dev/orderbook/engine/book/Order.java`
- `engine/src/main/java/dev/orderbook/engine/book/PriceLevel.java`
- `engine/src/main/java/dev/orderbook/engine/book/OrderBook.java`
- `engine/src/main/java/dev/orderbook/engine/book/TickArrayOrderBook.java` (V2 experiment)

## Why `long` Instead of `double` for Prices?
- IEEE-754 floating point cannot represent base-10 fractions like `0.10` or `0.01` exactly (`0.1 + 0.2 != 0.3`).
- In a matching engine, prices are map keys (`TreeMap<Long, PriceLevel>`). Rounding errors cause missed matches, wrong spreads, and broken audit totals.
- So prices are stored as **`long` in paise** (smallest currency unit): `10150` means `₹101.50`.

## The Three Data Structures in `OrderBook` (Version 1)
1. **`bids`: `TreeMap<Long, PriceLevel>`** with `Comparator.reverseOrder()` (highest bid first).
2. **`asks`: `TreeMap<Long, PriceLevel>`** in natural order (lowest ask first).
3. **`ordersById`: `HashMap<Long, Order>`** mapping order ID directly to the `Order` node.

Each `PriceLevel` is an **intrusive doubly linked list** (`order.previous` / `order.next` pointers stored directly on `Order`) maintaining:
- `head` (oldest order — matched first, strict FIFO),
- `tail` (newest order — appended here),
- `orderCount` and running `totalQuantity` (so snapshots are O(depth), not O(orders)).

## Why Not `java.util.LinkedList`?
- `LinkedList.remove(order)` has to **scan** the list to find the node → **O(N)**.
- With an intrusive doubly linked list + `HashMap<Long, Order>`, cancelling an order looks up the `Order` reference in O(1) and unlinks `prev.next = next; next.prev = prev` in **O(1)**.

## Time Complexities
| Operation | Complexity |
|---|---|
| Add resting limit order | O(log P) (where P = distinct active price levels) |
| Cancel order by ID | O(1) average (O(log P) only if removing the last order at that price empties the level) |
| Modify (reduce qty) | O(1) — updates `remainingQuantity` and `level.totalQuantity` in place, keeps FIFO position |
| Modify (price change / qty increase) | O(log P) — unlinks, re-matches, and re-queues at the back |
| Match best order | O(1) per fill, O(log P) per cleared price level |

## Worked Example (Be Able to Trace This!)
1. Sell 50 @ 101 (A) → rests on ask 101 `[A:50]`
2. Sell 30 @ 101 (B) → rests behind A on ask 101 `[A:50, B:30]`
3. Sell 40 @ 102 (C) → rests on ask 102 `[C:40]`
4. Buy 100 limit @ 102 (D):
   - Matches A: **50 @ 101** (resting price!), A filled & removed
   - Matches B: **30 @ 101**, B filled & removed, level 101 removed
   - Matches C: **20 @ 102**, C reduced to **20 resting** at 102
