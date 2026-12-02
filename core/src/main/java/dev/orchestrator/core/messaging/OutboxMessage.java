package dev.orchestrator.core.messaging;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A message waiting in the outbox to be published (ADR-0003).
 *
 * @param messageId   unique id that travels with the message, so consumers can drop duplicates
 * @param aggregateId the entity the message is about, for example a job id
 * @param type        message type, which also selects the routing key
 * @param payload     JSON body
 */
public record OutboxMessage(UUID messageId, UUID aggregateId, String type, String payload, Instant createdAt) {

    public OutboxMessage {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(aggregateId, "aggregateId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
