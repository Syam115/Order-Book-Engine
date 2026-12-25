# Architecture Decisions & Tradeoffs

## ADR-001: Single-Threaded Matching Engine
- **Decision:** Run all mutations across all order books on a single dedicated thread.
- **Why:** Zero locks, zero race conditions, deterministic replay, and simpler reasoning. With V1 `TreeMap`, a single thread already hits **1.91M ops/sec**.
- **Tradeoff:** One CPU core is the ceiling per engine instance.
- **Scaling path:** Partition symbols across N independent single-threaded shards (e.g., 10,000 symbols across 16–32 pinned shards) since books for different symbols share no state.

## ADR-002: Integer `long` Minor Units (Paise) Instead of `double`
- **Decision:** All prices are `long` in smallest currency units (e.g., `10150` = ₹101.50).
- **Why:** IEEE-754 `double` cannot represent `0.10` or `0.01` exactly, breaking equality checks, map keys, and deterministic trade totals.
- **Tradeoff:** Fixed decimal precision configured at the system level.

## ADR-003: Bounded Queues & Backpressure Policy
- **Decision:**
  - **Input queue (`ArrayBlockingQueue`) full:** reject immediately with `RejectReason.QUEUE_FULL` (HTTP `503 Service Unavailable`).
  - **Output queue (`ArrayBlockingQueue`) full:** matching thread waits (`put()`) and increments `outputBackpressureWaits`.
- **Why:** A slow browser or Kafka outage must **never silently lose trades**. Failing fast on ingress protects memory; blocking on egress preserves trade integrity.

## ADR-004: Journal Durability (`BUFFERED` vs `FSYNC`)
- **Decision:** Append every command to a binary file *before* applying it, supporting two explicit modes:
  - `BUFFERED` (default): flushes every 64 records to the OS page cache. Very fast (0.42 µs p50), but recent commands can be lost if the host loses power before the OS flushes.
  - `FSYNC`: calls `FileDescriptor.sync()` after every record. Survives power loss, but orders of magnitude slower due to disk flush latency.
- **Why:** Be honest about durability rather than claiming zero-loss persistence on buffered writes.

## ADR-005: Kafka Outage & Duplicate Trade Handling
- **Decision:** Kafka publishing runs asynchronously on the `event-publisher` thread, keyed by `symbol` (preserving per-symbol ordering), and is never called from the matching thread. The consumer inserts into PostgreSQL using `ON CONFLICT (trade_id) DO NOTHING`.
- **Why:** Kafka being slow or down cannot stall matching. If a consumer crashes after writing to Postgres and before committing its Kafka offset, redelivery is safely ignored.

## ADR-006: `engine` Module Zero-Framework Rule
- **Decision:** `engine/` depends only on the JDK (and JUnit 5 in test scope).
- **Why:** Fast compilation, clean separation of domain logic from Spring Boot/Kafka/HTTP, and easy standalone JMH benchmarking.
