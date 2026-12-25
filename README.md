# Java Limit Order Book & Matching Engine

A low-latency, deterministic, single-threaded Java 21 matching engine with price-time priority, binary command journaling & replay, Spring Boot REST/WebSocket API, asynchronous Kafka-to-PostgreSQL persistence, JMH/HdrHistogram benchmarks, and a live React trading UI.

> *Live demo link & GIF: deploy with `docker-compose up --build` (or add your Render/Railway/Fly.io URL here once deployed).*

## Architecture

```
Browser UI (React + Vite)
  | REST (/api/orders, /api/book, /api/trades, /api/stats)   ^ WebSocket (/ws/market/{symbol})
  v                                                          |
Spring Boot Server --> bounded input queue --> matching thread --> bounded output queue
                                                  |                     |
                                           command journal       publisher thread
                                                                   |          |
                                                              WebSocket    Kafka (key=symbol)
                                                                              |
                                                                    consumer --> PostgreSQL
```

## Key Features

- **Pure Java 21 `engine/` module** — zero runtime framework dependencies.
- **Price-time priority (FIFO)** — `TreeMap` price ladders + intrusive doubly linked `PriceLevel` lists + `HashMap` order-ID index for O(1) cancel & O(1) in-place quantity reduction.
- **Order types:** `LIMIT`, `MARKET`, `IOC` (Immediate-or-Cancel), `FOK` (Fill-or-Kill).
- **Operations:** Place, Cancel, Modify (qty reduction preserves FIFO priority; price change or qty increase moves to back and re-matches).
- **Multi-symbol & deterministic:** Isolated books (`ABC`, `XYZ`, `INFY`), strictly increasing sequence numbers, integer minor-unit (`long` paise) prices, zero randomness or wall-clock time in matching.
- **Journal & recovery:** Append-before-apply binary command journal (`BUFFERED` and `FSYNC` modes); tested with **100,000-command replay** asserting identical canonical book state & trade checksum.
- **Differential verification:** Fuzz-tested against a slow, obviously correct `NaiveMatchingEngine` across 5,000 randomized commands.
- **Live API & UI:** REST + WebSocket `/ws/market/{symbol}`, immutable published snapshots, rate-limited **Simulate market** button, depth-bar order book ladder, and live price chart.
- **Idempotent persistence:** Kafka topic `trades` keyed by symbol → PostgreSQL consumer using `ON CONFLICT (trade_id) DO NOTHING`.

## Quick Start

### Run tests (all Java modules)
```sh
mvn test
```

### Run locally (standalone server + UI, no Kafka/Docker needed)
```sh
# Terminal 1 — Start Spring Boot server on :8080
mvn -pl server spring-boot:run

# Terminal 2 — Start React UI on :5173
cd ui && npm install && npm run dev
```
Open http://localhost:5173 and click **Simulate market**.

### Run full stack with Docker Compose (Kafka + PostgreSQL + Server + Consumer + UI)
```sh
docker compose up --build
```

## Benchmarks (Measured)

**Hardware:** AMD Ryzen 7 7445HS (12 CPUs), 7.4 GiB RAM, Oracle JDK `21.0.12`, Linux WSL2.  
**Workload:** 60% new limit, 35% cancel, 5% market. See [docs/benchmarks.md](docs/benchmarks.md) for full details and reproduction commands.

| Benchmark | Throughput | Notes |
|---|---:|---|
| JMH V1 (`DefaultMatchingEngine`, `TreeMap`) | **1,909,322 ops/s** | Full validation, `clientOrderId` dedup, sequence numbers |
| JMH V2 (`TickArrayOrderBook`, flat array) | **14,069,016 ops/s** | Price-ladder microbenchmark only (no string dedup/events) |
| LoadGen `EngineOnly` (500k/s target) | **499,978 cmds/s** | p50 = **0.38 µs**, p99 = 33.91 ms (default GC, string IDs) |
| LoadGen `Engine+BufferedJournal` (250k/s target) | **249,993 cmds/s** | p50 = **0.42 µs**, p99 = 19.53 ms |

## Design Decisions & Tradeoffs

See [docs/design.md](docs/design.md) and [docs/decisions.md](docs/decisions.md):
- Single-threaded matching eliminates lock contention and guarantees deterministic replay.
- `long` paise avoids floating-point rounding bugs.
- Bounded input queue rejects fast (`503 QUEUE_FULL`); bounded output queue applies backpressure so trades are never silently dropped.
- Honest durability documentation: `BUFFERED` writes are fast but can lose the tail on hard crash; `FSYNC` is durable and much slower.

## What Did Not Solve Tail Latency Yet / Limitations

- Default G1GC + per-command `String` `clientOrderId` allocation produced multi-millisecond `p99` spikes in the coordinated-omission-aware fixed-rate load generator despite a **0.38 µs** median.
- Object pooling, primitive-key maps (`Long2ObjectHashMap`), ZGC/pre-touched heap, and an LMAX Disruptor ring buffer are the documented next optimizations.
- No authentication, real brokerage connectivity, or multi-shard symbol partitioning yet.

## Resume Summary (Measured Numbers Only)

- Built a single-threaded Java 21 matching engine with price-time priority, sustaining **1.91M ops/sec** in JMH benchmarks (**0.38 µs** median latency at 500k cmds/s in HdrHistogram load tests).
- Verified correctness with unit tests, invariant checks, differential fuzzing against a reference engine, and deterministic **100,000-command** binary journal replay.
- Added Spring Boot REST/WebSocket live market data, a React order-book UI, and idempotent asynchronous trade persistence using Kafka and PostgreSQL.
