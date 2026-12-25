# 03 — Binary Journal & Deterministic Recovery

## Files to Read
- `engine/src/main/java/dev/orderbook/engine/journal/CommandJournal.java`
- `engine/src/main/java/dev/orderbook/engine/journal/JournalReplayer.java`
- `engine/src/test/java/dev/orderbook/engine/journal/JournalReplayTest.java`

## Why Journal Commands Instead of Snapshotting the Book After Every Trade?
- Snapshotting the whole book on every order would copy thousands of orders and destroy throughput.
- Appending the tiny incoming command (`NewOrder`, `CancelOrder`, `ModifyOrder`) sequentially to an append-only file is fast and deterministic.
- Because the matching engine uses **no randomness and no wall-clock time**, replaying the command journal on restart rebuilds the **exact same book** and emits the **exact same trades**.

## Append Before Apply
In `EngineRuntime.processEnvelope()`:
1. First, `journal.append(seq, cmd)`.
2. Only then, `engine.apply(cmd, sink)`.

This guarantees that no trade can be emitted for a command that wasn't recorded in the journal.

## Durability Tradeoff (Be Honest in Interviews!)
- **`BUFFERED` (default):** Writes to a 64 KB `BufferedOutputStream` and flushes every 64 records to the OS page cache.
  - Pros: Very fast (~0.42 µs p50).
  - Cons: If the machine loses power or crashes before the OS flushes the page cache, the last few commands can be lost.
- **`FSYNC`:** Calls `out.flush()` + `fos.getFD().sync()` after every command.
  - Pros: Survives power loss (true crash durability).
  - Cons: Orders of magnitude slower because every command waits for disk sync latency.

## What Happens on a Partial Write / Halfway Crash?
- If the process crashes mid-record, the last bytes in the file are truncated.
- `JournalReplayer` catches `EOFException` while reading a trailing record and stops cleanly at the last complete command.
- Note: in production HFT/exchange systems you'd also add a length prefix + CRC32 checksum per record to detect torn/corrupted bytes even if the length is complete.

## Proof
- `JournalReplayTest` runs **100,000 random commands** across 3 symbols, closes the journal, replays it into a brand-new `DefaultMatchingEngine`, and asserts:
  - exact same command count (100,000),
  - exact same trade count and rolling trade checksum,
  - exact same `canonicalState()` across all books.
