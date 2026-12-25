package dev.orderbook.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TradeConsumerTest {
    @Test
    void ignoresDuplicateTradeIds() {
        SingleConnectionDataSource ds = new SingleConnectionDataSource(
                "jdbc:h2:mem:orderbook_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
                "sa",
                "",
                true
        );
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(ds);

        JdbcTemplate jdbc = new JdbcTemplate(ds);
        TradeConsumer consumer = new TradeConsumer(jdbc, new ObjectMapper());
        TradeConsumer.TradeMessage msg = new TradeConsumer.TradeMessage(
                "ABC-run1-1", "ABC", 10150L, 25L, 1L, 2L, "2026-12-25T12:00:00Z");

        assertEquals(1, consumer.persistIdempotently(msg));
        assertEquals(0, consumer.persistIdempotently(msg));
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM trades", Integer.class);
        assertEquals(1, count);
    }
}
