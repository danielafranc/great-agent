package dev.orchestrator.api.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the relay on a fixed delay. Turned off with {@code orchestrator.outbox.relay.enabled=false}. */
@Component
@ConditionalOnBooleanProperty(name = "orchestrator.outbox.relay.enabled", matchIfMissing = true)
class OutboxRelayScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayScheduler.class);

    private final OutboxRelay relay;

    OutboxRelayScheduler(OutboxRelay relay) {
        this.relay = relay;
    }

    // Fixed delay, not fixed rate: a slow run never overlaps with the next one in this instance.
    @Scheduled(fixedDelayString = "${orchestrator.outbox.relay.poll-interval:PT0.5S}")
    void poll() {
        try {
            int published = relay.drain();
            if (published > 0) {
                log.debug("outbox relay published {} message(s)", published);
            }
        } catch (RuntimeException e) {
            // For example the database is down. Log and let the next poll try again.
            log.warn("outbox relay poll failed: {}", e.toString());
        }
    }
}
