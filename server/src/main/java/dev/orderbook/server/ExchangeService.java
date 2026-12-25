package dev.orderbook.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.orderbook.engine.journal.CommandJournal;
import dev.orderbook.engine.matching.EngineRuntime;
import dev.orderbook.engine.model.BookSnapshot;
import dev.orderbook.engine.model.CancelOrder;
import dev.orderbook.engine.model.Command;
import dev.orderbook.engine.model.EngineEvent;
import dev.orderbook.engine.model.ModifyOrder;
import dev.orderbook.engine.model.NewOrder;
import dev.orderbook.engine.model.OpenOrderView;
import dev.orderbook.engine.model.OrderType;
import dev.orderbook.engine.model.Side;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class ExchangeService {
    private static final Logger log = LoggerFactory.getLogger(ExchangeService.class);
    private static final int MAX_RECENT_TRADES = 200;

    public record TradeView(
            String tradeId,
            long seq,
            String symbol,
            long makerOrderId,
            long takerOrderId,
            long price,
            long quantity,
            String executedAt) {
    }

    private final EngineProperties props;
    private final MarketWebSocketHandler wsHandler;
    private final ObjectMapper objectMapper;
    private final KafkaTemplate<String, String> kafkaTemplate;

    private final EngineRuntime runtime;
    private final Map<String, Deque<TradeView>> recentTradesBySymbol = new ConcurrentHashMap<>();
    private final AtomicBoolean publisherRunning = new AtomicBoolean(false);
    private final AtomicLong kafkaPublishFailures = new AtomicLong();
    private final AtomicLong kafkaPublishSuccess = new AtomicLong();
    private final AtomicLong simCounter = new AtomicLong();
    private final AtomicLong lastSimulateMillis = new AtomicLong();
    private final String instancePrefix = Long.toString(Instant.now().toEpochMilli(), 36);
    private Thread publisherThread;

    public ExchangeService(
            EngineProperties props,
            MarketWebSocketHandler wsHandler,
            ObjectMapper objectMapper,
            @Autowired(required = false) KafkaTemplate<String, String> kafkaTemplate) {
        this.props = props;
        this.wsHandler = wsHandler;
        this.objectMapper = objectMapper;
        this.kafkaTemplate = kafkaTemplate;

        CommandJournal.Durability durability = "FSYNC".equalsIgnoreCase(props.journalDurability())
                ? CommandJournal.Durability.FSYNC
                : CommandJournal.Durability.BUFFERED;
        Path journalPath = (props.journalPath() == null || props.journalPath().isBlank())
                ? null
                : Path.of(props.journalPath());

        this.runtime = new EngineRuntime(
                props.symbols(),
                props.inputQueueCapacity(),
                props.outputQueueCapacity(),
                journalPath,
                durability,
                props.snapshotDepth()
        );
        for (String sym : props.symbols()) {
            recentTradesBySymbol.put(sym, new ConcurrentLinkedDeque<>());
        }
        wsHandler.setSnapshotProvider(runtime::latestSnapshot);
    }

    @PostConstruct
    public void start() {
        runtime.start();
        publisherRunning.set(true);
        publisherThread = new Thread(this::publisherLoop, "event-publisher");
        publisherThread.setDaemon(true);
        publisherThread.start();
        log.info("OrderBook engine started symbols={} replayedCommands={} kafkaEnabled={}",
                runtime.symbols(), runtime.replayedCommands(), isKafkaEnabled());
    }

    @PreDestroy
    public void stop() {
        publisherRunning.set(false);
        if (publisherThread != null) {
            try {
                publisherThread.join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        runtime.close();
    }

    public Set<String> symbols() {
        return runtime.symbols();
    }

    public CompletableFuture<EngineRuntime.CommandOutcome> submit(Command command) {
        return runtime.submit(command);
    }

    public BookSnapshot book(String symbol, int depth) {
        BookSnapshot snap = runtime.latestSnapshot(symbol.toUpperCase());
        if (snap == null) {
            return null;
        }
        if (depth >= snap.bids().size() && depth >= snap.asks().size()) {
            return snap;
        }
        return new BookSnapshot(
                snap.seq(),
                snap.symbol(),
                snap.bids().subList(0, Math.min(depth, snap.bids().size())),
                snap.asks().subList(0, Math.min(depth, snap.asks().size())),
                snap.bestBid(),
                snap.bestAsk(),
                snap.spread()
        );
    }

    public List<OpenOrderView> openOrders(String symbol) {
        return runtime.latestOpenOrders(symbol.toUpperCase());
    }

    public List<TradeView> recentTrades(String symbol, int limit) {
        Deque<TradeView> deque = recentTradesBySymbol.get(symbol.toUpperCase());
        if (deque == null) {
            return List.of();
        }
        List<TradeView> out = new ArrayList<>(Math.min(limit, deque.size()));
        int i = 0;
        for (TradeView t : deque) {
            if (i++ >= limit) break;
            out.add(t);
        }
        return out;
    }

    public Map<String, Object> stats() {
        EngineRuntime.StatsSnapshot s = runtime.stats();
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("commandsProcessed", s.commandsProcessed());
        map.put("tradesExecuted", s.tradesExecuted());
        map.put("rejectedCommands", s.rejectedCommands());
        map.put("throughputCmdsPerSec", Math.round(s.throughputCmdsPerSec()));
        map.put("p50Nanos", s.p50Nanos());
        map.put("p99Nanos", s.p99Nanos());
        map.put("p999Nanos", s.p999Nanos());
        map.put("inputQueueSize", s.inputQueueSize());
        map.put("inputQueueCapacity", s.inputQueueCapacity());
        map.put("outputQueueSize", s.outputQueueSize());
        map.put("outputQueueCapacity", s.outputQueueCapacity());
        map.put("outputBackpressureWaits", s.outputBackpressureWaits());
        map.put("replayedCommands", runtime.replayedCommands());
        map.put("kafkaEnabled", isKafkaEnabled());
        map.put("kafkaPublished", kafkaPublishSuccess.get());
        map.put("kafkaFailures", kafkaPublishFailures.get());
        return map;
    }

    /**
     * Rate-limited market activity generator for the UI demo button.
     * Returns -1 if called faster than once every 400ms.
     */
    public int simulateMarket(String symbol, int requestedCount) {
        long now = System.currentTimeMillis();
        long prev = lastSimulateMillis.get();
        if (now - prev < 400L || !lastSimulateMillis.compareAndSet(prev, now)) {
            return -1;
        }
        String sym = symbol.toUpperCase();
        if (!runtime.symbols().contains(sym)) {
            return 0;
        }
        int count = Math.max(1, Math.min(requestedCount, 30));
        BookSnapshot snap = runtime.latestSnapshot(sym);
        long mid = (snap != null && snap.bestBid() > 0 && snap.bestAsk() > 0)
                ? (snap.bestBid() + snap.bestAsk()) / 2
                : defaultMidPrice(sym);

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        for (int i = 0; i < count; i++) {
            Side side = rng.nextBoolean() ? Side.BUY : Side.SELL;
            long offset = rng.nextLong(-150, 151);
            long price = Math.max(100, mid + offset);
            OrderType type = rng.nextInt(10) == 0 ? OrderType.MARKET : OrderType.LIMIT;
            long qty = rng.nextLong(5, 80);
            String cid = "sim-" + instancePrefix + "-" + simCounter.incrementAndGet();
            runtime.submit(new NewOrder(cid, sym, side, type, type == OrderType.MARKET ? 0 : price, qty));
        }
        return count;
    }

    private long defaultMidPrice(String symbol) {
        return switch (symbol) {
            case "XYZ" -> 25000L;
            case "INFY" -> 150000L;
            default -> 10000L;
        };
    }

    private void publisherLoop() {
        long lastBookPushNanos = 0L;
        while (publisherRunning.get() || !runtime.outputQueue().isEmpty()) {
            EngineEvent event;
            try {
                event = runtime.outputQueue().poll(10, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (event == null) {
                continue;
            }

            if (event instanceof EngineEvent.TradeExecuted t) {
                String tradeId = t.symbol() + "-" + instancePrefix + "-" + t.tradeId();
                TradeView view = new TradeView(
                        tradeId,
                        t.seq(),
                        t.symbol(),
                        t.makerOrderId(),
                        t.takerOrderId(),
                        t.price(),
                        t.quantity(),
                        Instant.now().toString()
                );
                Deque<TradeView> deque = recentTradesBySymbol.computeIfAbsent(t.symbol(), k -> new ConcurrentLinkedDeque<>());
                deque.addFirst(view);
                while (deque.size() > MAX_RECENT_TRADES) {
                    deque.pollLast();
                }

                wsHandler.broadcast(t.symbol(), Map.of("type", "trade", "symbol", t.symbol(), "data", view));
                publishToKafka(view);
            }

            long now = System.nanoTime();
            String sym = eventSymbol(event);
            if (sym != null && (now - lastBookPushNanos) > 20_000_000L) {
                BookSnapshot snap = runtime.latestSnapshot(sym);
                if (snap != null) {
                    wsHandler.broadcast(sym, Map.of("type", "book", "symbol", sym, "data", snap));
                    lastBookPushNanos = now;
                }
            }
        }
    }

    private void publishToKafka(TradeView view) {
        if (!isKafkaEnabled() || kafkaTemplate == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(view);
            kafkaTemplate.send(props.kafka().topic(), view.symbol(), json)
                    .whenComplete((res, ex) -> {
                        if (ex != null) {
                            kafkaPublishFailures.incrementAndGet();
                            log.warn("Kafka publish failed for trade {}: {}", view.tradeId(), ex.getMessage());
                        } else {
                            kafkaPublishSuccess.incrementAndGet();
                        }
                    });
        } catch (Exception e) {
            kafkaPublishFailures.incrementAndGet();
            log.warn("Failed to enqueue Kafka trade {}: {}", view.tradeId(), e.getMessage());
        }
    }

    private boolean isKafkaEnabled() {
        return props.kafka() != null && props.kafka().enabled();
    }

    private static String eventSymbol(EngineEvent event) {
        if (event instanceof EngineEvent.Accepted a) return a.symbol();
        if (event instanceof EngineEvent.Rejected r) return r.symbol();
        if (event instanceof EngineEvent.TradeExecuted t) return t.symbol();
        if (event instanceof EngineEvent.Cancelled c) return c.symbol();
        if (event instanceof EngineEvent.Modified m) return m.symbol();
        return null;
    }
}
