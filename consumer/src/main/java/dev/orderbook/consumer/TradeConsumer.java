package dev.orderbook.consumer;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;

/**
 * Consumes trades from Kafka topic "trades" and inserts them idempotently into PostgreSQL.
 * Duplicate messages (from consumer restarts or retries) are ignored via ON CONFLICT DO NOTHING.
 */
@Component
public class TradeConsumer {
    private static final Logger log = LoggerFactory.getLogger(TradeConsumer.class);

    private static final String INSERT_SQL = """
            INSERT INTO trades (trade_id, symbol, price, qty, maker_order_id, taker_order_id, executed_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TradeMessage(
            String tradeId,
            String symbol,
            long price,
            long quantity,
            long makerOrderId,
            long takerOrderId,
            String executedAt) {
    }

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public TradeConsumer(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "trades", groupId = "trade-persister")
    public void onMessage(String payload) throws Exception {
        TradeMessage msg = objectMapper.readValue(payload, TradeMessage.class);
        int inserted = persistIdempotently(msg);
        if (inserted == 0) {
            log.debug("Ignored duplicate trade_id={}", msg.tradeId());
        }
    }

    public int persistIdempotently(TradeMessage msg) {
        Timestamp executedAt = Timestamp.from(Instant.parse(msg.executedAt()));
        try {
            return jdbcTemplate.update(
                    INSERT_SQL,
                    msg.tradeId(),
                    msg.symbol(),
                    msg.price(),
                    msg.quantity(),
                    msg.makerOrderId(),
                    msg.takerOrderId(),
                    executedAt
            );
        } catch (DuplicateKeyException duplicate) {
            return 0;
        }
    }
}
