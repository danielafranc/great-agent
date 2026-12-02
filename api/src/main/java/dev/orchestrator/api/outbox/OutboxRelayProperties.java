package dev.orchestrator.api.outbox;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings under {@code orchestrator.outbox.relay}.
 *
 * @param enabled        turns the scheduled relay on or off; tests switch it off to drive it by hand
 * @param pollInterval   pause between polls when the outbox is empty
 * @param batchSize      max rows locked and published per transaction
 * @param confirmTimeout how long to wait for the broker to confirm one message
 */
@ConfigurationProperties("orchestrator.outbox.relay")
public record OutboxRelayProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("PT0.5S") Duration pollInterval,
        @DefaultValue("100") int batchSize,
        @DefaultValue("PT5S") Duration confirmTimeout) {

    public OutboxRelayProperties {
        if (batchSize < 1) {
            throw new IllegalArgumentException("orchestrator.outbox.relay.batch-size must be at least 1");
        }
    }
}
