# Benchmarks — Measured Results

All numbers below were measured directly on this machine. Nothing is extrapolated or fabricated.

## Hardware & Environment

- **CPU:** AMD Ryzen 7 7445HS (12 logical CPUs)
- **RAM:** 7.4 GiB total (6.1 GiB available during run)
- **OS:** Linux (WSL2, kernel `6.18.33.2-microsoft-standard-wsl2`, `amd64`)
- **JDK:** Oracle JDK `21.0.12+7-LTS-205` (HotSpot 64-Bit Server VM)
- **JVM flags:** Default (`-XX:MaxHeapSize` ≈ 1894 MB in LoadGenerator, `<none>` in JMH)
- **Workload mix:** 60% new limit orders, 35% cancels, 5% market orders (seeded, deterministic)

## 1. JMH Engine Throughput (Single-Threaded, No Network/Disk)

Command:

```sh
java -jar benchmarks/target/benchmarks.jar -wi 2 -i 3 -f 1 -bm thrpt -tu s
```

| Benchmark | Description | Throughput (ops/s) | Min – Max |
|---|---|---:|---:|
| `v1TreeMapEngineMixed` | Full `DefaultMatchingEngine` (`TreeMap` + `PriceLevel` + `HashMap` + validation + `clientOrderId` dedup + seq numbers) | **1,909,322** | 1.57M – 2.20M |
| `v2TickArrayBookMixed` | Experimental `TickArrayOrderBook` (flat tick-indexed `PriceLevel[]`, no `TreeMap`, no `Long` price boxing) | **14,069,016** | 13.64M – 14.42M |

> **Honest note on V1 vs V2:** V2 (`TickArrayOrderBook`) isolates the price-ladder data structure optimization and omits `clientOrderId` string deduplication, command validation, and `EventSink` dispatch. Do **not** quote 14M ops/s as full end-to-end engine throughput. The realistic full-engine V1 baseline is **1.91M ops/sec**.

## 2. Fixed-Rate Load Generator (HdrHistogram, Coordinated Omission Avoided)

The load generator schedules each command at a fixed target arrival timestamp (`scheduledNanos += intervalNanos`) and records `now - scheduledNanos` so pauses are **not** hidden.

```sh
java -cp benchmarks/target/benchmarks.jar dev.orderbook.benchmarks.LoadGenerator 500000 500000 false
java -cp benchmarks/target/benchmarks.jar dev.orderbook.benchmarks.LoadGenerator 500000 250000 true
```

| Mode | Target Rate | Actual Rate | p50 | p99 | p99.9 | max |
|---|---:|---:|---:|---:|---:|---:|
| `EngineOnly` | 500,000/s | 499,978 cmds/s | **0.38 µs** | 33.91 ms | 39.65 ms | 40.04 ms |
| `Engine+BufferedJournal` | 250,000/s | 249,993 cmds/s | **0.42 µs** | 19.53 ms | 34.37 ms | 35.98 ms |

### What the tail latency taught us

- Median (`p50`) matching latency is **sub-microsecond** (~380 ns engine-only, ~420 ns with buffered binary journal writes).
- At 250k–500k cmds/s with default JVM flags and string `clientOrderId` allocation (`"o-" + i`) on every order, G1 young/mixed GC pauses and OS scheduling jitter dominate `p99` / `p99.9` when measured honestly without coordinated omission.
- **Next steps to reduce p99:**
  1. Reuse `Order` objects via an object pool and replace `String` client order IDs on the hot path with primitive `long` IDs.
  2. Use primitive collections (e.g., Agrona `Long2ObjectHashMap`) to eliminate `Long` boxing in `ordersById`.
  3. Test `-XX:+UseZGC` / pre-sized heap (`-Xms2g -Xmx2g -XX:+AlwaysPreTouch`) and pin the matching thread with taskset.
  4. Replace `ArrayBlockingQueue` with an LMAX Disruptor / lock-free SPSC ring buffer between API and matching threads.
