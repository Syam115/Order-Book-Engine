# Interview Study Roadmap — OrderBook Project

This folder gives you everything you need to explain **every part** of this project confidently in HFT and top-tech SDE interviews.

## 2-Minute Elevator Pitch

> "I built a deterministic, single-threaded limit order book and matching engine in pure Java 21 with price-time priority. It uses `TreeMap` price ladders, intrusive doubly linked `PriceLevel` queues, and a `HashMap` order-ID index for O(1) cancels and in-place quantity reductions. All matching runs on one lock-free thread isolated behind bounded queues, appending every command to a binary journal before applying it so restarts rebuild the exact same book (tested with 100,000 commands). In JMH benchmarks it sustains **1.91M ops/sec**, and in a fixed-rate HdrHistogram load test at 500k cmds/sec it achieved **0.38 µs median latency**. Around it, I built a Spring Boot REST/WebSocket API, a React trading UI, and an asynchronous Kafka-to-PostgreSQL consumer with idempotent duplicate handling."

## Reading Order (about 60–90 minutes total)

| Step | Read this guide | Open these source files alongside |
|---:|---|---|
| 1 | [01-core-data-structures.md](01-core-data-structures.md) | `engine/.../book/Order.java`, `PriceLevel.java`, `OrderBook.java` |
| 2 | [02-matching-and-concurrency.md](02-matching-and-concurrency.md) | `engine/.../matching/DefaultMatchingEngine.java`, `EngineRuntime.java` |
| 3 | [03-journal-and-recovery.md](03-journal-and-recovery.md) | `engine/.../journal/CommandJournal.java`, `JournalReplayer.java`, `JournalReplayTest.java` |
| 4 | [04-kafka-postgres-architecture.md](04-kafka-postgres-architecture.md) | `server/.../ExchangeService.java`, `consumer/.../TradeConsumer.java` |
| 5 | [05-benchmarks-and-tuning.md](05-benchmarks-and-tuning.md) | `benchmarks/.../MatchingEngineBenchmark.java`, `LoadGenerator.java`, `docs/benchmarks.md` |
| 6 | [06-interview-qa.md](06-interview-qa.md) | Practice answering out loud without looking at code |

## What to Draw on a Whiteboard

```
Browser UI
  | REST (POST/DELETE/PATCH /api/orders)    ^ WebSocket (/ws/market/{symbol})
  v                                         |
Spring Boot Server --> bounded input queue --> SINGLE matching thread --> bounded output queue
                                                  |                          |
                                           command journal           publisher thread
                                        (append before apply)          |          |
                                                                  WebSocket    Kafka (key=symbol)
                                                                                  |
                                                                        consumer --> PostgreSQL
```
