package dev.orderbook.server;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "app")
public record EngineProperties(
        List<String> symbols,
        int inputQueueCapacity,
        int outputQueueCapacity,
        int snapshotDepth,
        String journalPath,
        String journalDurability,
        KafkaProperties kafka) {

    public record KafkaProperties(boolean enabled, String topic) {}
}
