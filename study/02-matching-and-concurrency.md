# 02 — Matching Logic & Concurrency

## Files to Read
- `engine/src/main/java/dev/orderbook/engine/matching/DefaultMatchingEngine.java`
- `engine/src/main/java/dev/orderbook/engine/matching/EngineRuntime.java`
- `engine/src/main/java/dev/orderbook/engine/matching/NaiveMatchingEngine.java`

## Why Is Matching Single-Threaded?
1. **Zero locks:** Only the `matching-engine` thread ever touches `OrderBook`, `seenClientOrderIds`, sequence counters, or the journal. No `synchronized`, no deadlocks, no lock contention.
2. **CPU cache friendliness:** One thread keeps the active price levels hot in L1/L2 cache instead of bouncing cache lines across cores.
3. **Determinism:** Orders execute strictly in the sequence they enter the input queue. Replaying the same commands always produces the exact same trades.

## Queue Isolation & Backpressure (`EngineRuntime`)
- **Input queue (`ArrayBlockingQueue`, fixed size 8,192):**
  - HTTP threads call `inputQueue.offer(...)`.
  - If full → immediately returns `RejectReason.QUEUE_FULL` (HTTP `503`). Never blocks unboundedly or OOMs.
- **Output queue (`ArrayBlockingQueue`, fixed size 32,768):**
  - Matching thread emits events (`Accepted`, `Rejected`, `TradeExecuted`, `Cancelled`, `Modified`).
  - If full (slow browser/Kafka) → matching thread calls `put()` and increments `outputBackpressureWaits`. **Trades are never silently dropped.**
- **Read path (snapshots):**
  - The server **never** reads the live `OrderBook` from an HTTP or WebSocket thread.
  - The matching thread publishes immutable `BookSnapshot` and `OpenOrderView` copies into an `AtomicReference`.

## Order Types Supported
- **`LIMIT`:** Matches at limit price or better; unfilled remainder rests in the book.
- **`MARKET`:** Matches at best available prices; unfilled remainder is cancelled.
- **`IOC` (Immediate-or-Cancel):** Like limit, but unfilled remainder is cancelled instead of resting.
- **`FOK` (Fill-or-Kill):** Checks `availableLiquidity()` first; rejected completely if full quantity cannot fill immediately.

## How We Proved Correctness
- **Differential testing (`DifferentialAndInvariantTest.java`):** We wrote a slow, obviously correct `NaiveMatchingEngine` backed by plain `ArrayList`s and linear scans. We fed **5,000 random commands** across 3 symbols into both engines and asserted every single trade and final resting book state were 100% identical.
- **Invariants:** After random commands, `bestBid < bestAsk`, no resting quantity is `<= 0`, no empty price levels remain, and `PriceLevel` totals match the sum of its orders.
