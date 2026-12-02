package dev.orchestrator.api.outbox;

import dev.orchestrator.core.messaging.OutboxMessage;

/**
 * Sends one outbox message to the broker. It must return only once the broker has taken
 * responsibility for the message, and throw otherwise, so the relay never marks a lost message
 * as published.
 */
public interface OutboxPublisher {

    void publish(OutboxMessage message);
}
