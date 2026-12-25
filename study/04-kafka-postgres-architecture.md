# 04 — Kafka, PostgreSQL & Running Full Stack

## Files to Read
- `server/src/main/java/dev/orderbook/server/ExchangeService.java`
- `server/src/main/resources/application.yml`
- `consumer/src/main/java/dev/orderbook/consumer/TradeConsumer.java`
- `consumer/src/main/resources/schema.sql`
- `docker-compose.yml`

## Are Kafka and PostgreSQL Running Right Now?
- **No.** When you run `mvn -pl server spring-boot:run`, `app.kafka.enabled` defaults to `false`.
- All live state (books, recent 200 trades per symbol, open orders) is served from **in-memory structures**, and accepted commands are written to the local binary journal (`./data/commands.journal`).
- That lets anyone run the server + UI in 10 seconds with zero external infrastructure.

## What Changes When You Run Kafka + PostgreSQL + `consumer`?
When you start everything with `docker compose up --build` (or set `KAFKA_ENABLED=true`):
1. The `event-publisher` thread (NOT the matching thread!) asynchronously publishes every executed trade to Kafka topic **`trades`**, keyed by **`symbol`**.
   - Keying by `symbol` ensures all trades for `ABC` go to the same Kafka partition and stay strictly in order.
2. The separate **`consumer`** service reads from Kafka (`group-id: trade-persister`, `enable-auto-commit: false`, `ack-mode: record`).
3. It inserts each trade into PostgreSQL table:
   ```sql
   trades(trade_id PRIMARY KEY, symbol, price, qty, maker_order_id, taker_order_id, executed_at)
   ```
4. **Permanent history:** Even if you restart the server or clear recent in-memory trades, PostgreSQL still holds every executed trade.
5. **No impact on matching latency:** Because Kafka publishing happens on the `event-publisher` thread behind the bounded output queue, the matching thread never waits on Kafka or Postgres.

## What Happens If Kafka Is Down?
- The `matching-engine` thread keeps matching orders because it only pushes to the in-memory `outputQueue`.
- The `event-publisher` thread calls `kafkaTemplate.send(...)` asynchronously with short timeouts (`max.block.ms: 500`, `request.timeout.ms: 2000`). Failures increment `kafkaFailures` in `/api/stats` and log a warning without crashing the server.
- Note for interviews: in a production exchange, you'd add a durable outbox / replay cursor from the command journal (or retry topic) so zero trades are lost during an extended Kafka outage.

## What Happens If a Consumer Restarts and Receives a Trade Twice?
- Kafka provides **at-least-once delivery**. If the consumer writes a row to Postgres and crashes before committing its Kafka offset, Kafka redelivers that trade on restart.
- `trade_id` is a `PRIMARY KEY` formatted as `<symbol>-<instancePrefix>-<counter>` (unique across restarts!).
- `TradeConsumer.persistIdempotently()` catches Spring's `DuplicateKeyException` and returns `0`, cleanly ignoring the duplicate.
