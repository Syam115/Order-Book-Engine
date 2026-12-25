# 06 — Interview Q&A Cheat Sheet

Practice answering each of these in 30–60 seconds without looking at code:

### 1. Why is matching single-threaded?
> Zero locks, zero race conditions, CPU cache locality, and deterministic replay. One thread already hits **1.91M ops/sec** in our V1 JMH benchmark.

### 2. What is the time complexity of add, cancel, and match?
> With `TreeMap` + intrusive doubly linked `PriceLevel` + `HashMap<Long, Order>`: add is **O(log P)**, cancel is **O(1)** average (O(log P) if the price level becomes empty), reduce-qty modify is **O(1)**, and match is **O(1)** per fill plus **O(log P)** per cleared level.

### 3. Why `long` instead of `double`?
> Floating-point numbers cannot represent decimal fractions like `0.10` exactly. Using `long` in paise guarantees exact equality, clean map keys, and deterministic trade totals.

### 4. What happens if Kafka is down?
> Matching is completely unaffected because only the `event-publisher` thread talks to Kafka asynchronously with short timeouts. Failures are logged and counted via `/api/stats` (`kafkaFailures`). If the bounded output queue fills up, backpressure slows intake rather than silently dropping trades.

### 5. What happens if the process crashes halfway through?
> Because we append each command to the binary journal *before* applying it, restarting replays the file to rebuild the exact same book. In `BUFFERED` mode, a few unflushed records in the OS page cache can be lost on hard power loss; `FSYNC` mode survives power loss at much lower throughput. Truncated tail bytes are handled via `EOFException`.

### 6. Where are objects allocated, and how does that affect GC?
> `Order`, `PriceLevel`, boxed `Long` keys, `NewOrder` records, and `String` `clientOrderId`s allocate on the heap. Under 500k cmds/sec with default G1GC, those allocations cause rare GC pauses that show up in `p99` (**33.9 ms**) even though median (`p50`) matching is **0.38 µs**.

### 7. What would you optimize next?
> Object pooling for `Order`, primitive-key maps (`Long2ObjectHashMap`), replacing `TreeMap` with a tick-indexed array across the full engine (our isolated V2 microbenchmark showed 7.4× higher ladder throughput), switching from `ArrayBlockingQueue` to an LMAX Disruptor ring buffer, and profiling with async-profiler / JFR before keeping each change.

### 8. How would you scale to 10,000 symbols?
> Symbols don't share order book state. Shard symbols across `N` independent single-threaded matching engines (e.g., `hash(symbol) % N`), each pinned to its own CPU core with its own journal, input/output ring buffers, and Kafka partition key.
