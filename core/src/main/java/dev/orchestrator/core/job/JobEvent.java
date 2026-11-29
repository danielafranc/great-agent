package dev.orchestrator.core.job;

import java.time.Instant;
import java.util.Objects;

/**
 * One line of a job history (RF-03). Events are append-only: they are never updated or deleted,
 * so the history explains how the job reached its current status.
 *
 * @param from   status before the event, or null for the creation event
 * @param detail human-readable context such as a failure reason or worker id; may be null
 */
public record JobEvent(JobId jobId, JobEventType type, JobStatus from, JobStatus to, String detail,
                       Instant occurredAt) {

    public JobEvent {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
