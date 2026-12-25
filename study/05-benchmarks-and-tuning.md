# 05 — Benchmarks & Performance Tuning

## Files to Read
- `benchmarks/src/main/java/dev/orderbook/benchmarks/MatchingEngineBenchmark.java`
- `benchmarks/src/main/java/dev/orderbook/benchmarks/LoadGenerator.java`
- `docs/benchmarks.md`

## Our Real Measured Numbers
**Hardware:** AMD Ryzen 7 7445HS (12 CPUs), 7.4 GiB RAM, Oracle JDK `21.0.12`, Linux WSL2.  
**Workload:** 60% new limit, 35% cancel, 5% market.

| Test | Throughput | Latency |
|---|---:|---|
| JMH V1 (`DefaultMatchingEngine`, `TreeMap`) | **1,909,322 ops/s** | Full engine (validation + dedup + seq) |
| JMH V2 (`TickArrayOrderBook`, flat array) | **14,069,016 ops/s** | Price-ladder microbenchmark only |
| LoadGen `EngineOnly` (500k/s target) | **499,978 cmds/s** | **p50 = 0.38 µs**, p99 = 33.91 ms |
| LoadGen `Engine+BufferedJournal` (250k/s target) | **249,993 cmds/s** | **p50 = 0.42 µs**, p99 = 19.53 ms |

## Crucial Concept: Coordinated Omission
- **Bad benchmark:** send order → wait for finish → measure time → immediately send next order. If a GC pause stalls the engine for 30 ms, you only record **1** slow sample and accidentally skip sending all the orders that would have queued up during that pause!
- **Good benchmark (our `LoadGenerator`):** schedule each command at a fixed target time (`scheduledNanos += intervalNanos`) and measure `now - scheduledNanos`.
- That's why our `p50` is **0.38 µs** (real matching speed!) while `p99` honestly reveals the GC/scheduling stall (~33.9 ms at 500k/s with default flags and string `clientOrderId` allocation).

## Honest V1 vs V2 Framing
- V2 (`TickArrayOrderBook`) replaced `TreeMap<Long, PriceLevel>` with a flat `PriceLevel[]` array indexed by `(price - minPrice)`.
- In the JMH microbenchmark it was **7.4× faster** (14.07M vs 1.91M ops/s), **but** it intentionally omitted `clientOrderId` string dedup, validation, and `EventSink` dispatch.
- Always state that caveat in interviews — senior interviewers love engineering honesty.

## Where Objects Are Allocated (GC Pressure) & How to Fix `p99`
1. `new Order(...)` on every resting order → **Object pool** (pre-allocated ring/free list).
2. `Long` boxing keys in `TreeMap<Long, PriceLevel>` and `HashMap<Long, Order>` → **primitive maps** (e.g., Agrona `Long2ObjectHashMap`) + tick array.
3. `String` `clientOrderId` concatenation/storage in `HashSet<String>` → primitive `long` client IDs on the hot path.
4. `ArrayBlockingQueue` locking → **LMAX Disruptor / SPSC ring buffer**.
5. Default G1GC sizing → pre-sized heap (`-Xms2g -Xmx2g -XX:+AlwaysPreTouch`) or **ZGC** (`-XX:+UseZGC`).
