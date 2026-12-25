# System Design — OrderBook Matching Engine

## Overview

A low-latency, deterministic, single-threaded limit order book and matching engine written in pure Java 21, paired with a Spring Boot REST/WebSocket API, Kafka-to-PostgreSQL trade persister, JMH/HdrHistogram benchmarks, and a React trading UI.

## Architecture

```
Browser UI (React + Vite)
   | REST (/api/orders, /api/book, /api/trades, /api/stats)
   | WebSocket (/ws/market/{symbol})
   v
Spring Boot Server
   |--> bounded input queue (ArrayBlockingQueue, rejects with 503 QUEUE_FULL)
   v
Single Matching Thread (locks: NONE)
   |--> CommandJournal (append BEFORE apply, BUFFERED or FSYNC)
   |--> DefaultMatchingEngine (TreeMap + intrusive doubly linked PriceLevel + HashMap)
   |--> AtomicReference<Map<String, BookSnapshot>> (immutable snapshots for readers)
   |--> bounded output queue (ArrayBlockingQueue, backpressure wait — never drops trades)
   v
Publisher Thread
   |--> WebSocket broadcast (book snapshots + trades)
   |--> Kafka producer (topic: trades, keyed by symbol, async)
          |
          v
Consumer Service (Spring Kafka + JDBC)
   |--> PostgreSQL (INSERT ... ON CONFLICT (trade_id) DO NOTHING)
```

## Module Layout

| Module | Purpose | Key Constraint |
|---|---|---|
| `engine/` | Core model, `OrderBook`, `PriceLevel`, `TickArrayOrderBook`, `DefaultMatchingEngine`, `NaiveMatchingEngine`, `EngineRuntime`, `CommandJournal`, `JournalReplayer` | **Pure Java 21, zero runtime framework dependencies** |
| `server/` | Spring Boot REST API, WebSocket `/ws/market/{symbol}`, publisher thread, Kafka producer, rate-limited simulator | Never touches the live `OrderBook` from HTTP/WS threads |
| `consumer/` | Spring Kafka listener persisting trades idempotently into PostgreSQL | Safe across restarts and redeliveries via `trade_id` PK + `ON CONFLICT DO NOTHING` |
| `benchmarks/` | JMH microbenchmarks (V1 vs V2) + fixed-rate `HdrHistogram` load generator | Avoids coordinated omission by scheduling from fixed target timestamps |
| `ui/` | React + Vite live trading terminal | Connects via REST + WebSocket with live depth bars and sparkline |

## Threading & Isolation Rules

1. **Single writer:** Only the `matching-engine` thread mutates `OrderBook`, `seenClientOrderIds`, sequence numbers, and `CommandJournal`.
2. **Zero external I/O on the hot path:** The matching thread never calls PostgreSQL, Kafka, HTTP, or WebSocket sockets.
3. **Determinism:** No `System.currentTimeMillis()`, `Math.random()`, or UUIDs inside matching logic. The same journal always produces the exact same trades and resting book.
4. **Bounded queues:**
   - Input queue full → immediate rejection (`RejectReason.QUEUE_FULL` → HTTP `503`).
   - Output queue full → matching thread blocks (`put()`) and increments `outputBackpressureWaits`. Trades are **never silently dropped**.
5. **Immutable read path:** Readers (`GET /api/book/{symbol}`, `GET /api/orders`, WebSocket connect) read immutable `BookSnapshot` and `OpenOrderView` copies published via `AtomicReference`.

## Time Complexities (V1 `OrderBook`)

| Operation | Complexity | Why |
|---|---|---|
| Add resting order | O(log P) | `TreeMap` insert for new price level + O(1) tail append to `PriceLevel` |
| Cancel order by ID | O(1) avg (O(log P) if level empties) | `HashMap` lookup + O(1) intrusive doubly linked list unlink |
| Modify (qty reduction) | O(1) avg | Unchanged price & lower qty preserves FIFO position in place |
| Modify (price / qty increase) | O(log P) | Unlink + re-match + re-queue at tail |
| Match best price | O(1) per fill + O(log P) per cleared level | `firstEntry()` + head of FIFO list |
| Snapshot top K | O(K) | `PriceLevel` maintains running `totalQuantity` and `orderCount` |
