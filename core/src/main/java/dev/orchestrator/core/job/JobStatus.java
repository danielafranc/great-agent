package dev.orchestrator.core.job;

import java.util.EnumSet;
import java.util.Set;

/**
 * The six states of a job lifecycle. Each state knows which states it may move to, so an illegal
 * transition (for example reopening a cancelled job) fails fast instead of corrupting data.
 *
 * <pre>
 * QUEUED --lease--> RUNNING --tests green--> PR_OPENED
 *   |  ^              |
 *   |  +--backoff-- FAILED_ATTEMPT --no retries left--> DEAD_LETTERED --manual requeue--> QUEUED
 *   v                 | (error, timeout or expired lease)
 * CANCELLED <---------+ (from QUEUED or RUNNING)
 * </pre>
 */
public enum JobStatus {
    QUEUED,
    RUNNING,
    FAILED_ATTEMPT,
    PR_OPENED,
    DEAD_LETTERED,
    CANCELLED;

    public Set<JobStatus> allowedNext() {
        return switch (this) {
            case QUEUED -> EnumSet.of(RUNNING, CANCELLED);
            case RUNNING -> EnumSet.of(PR_OPENED, FAILED_ATTEMPT, CANCELLED);
            case FAILED_ATTEMPT -> EnumSet.of(QUEUED, DEAD_LETTERED);
            case DEAD_LETTERED -> EnumSet.of(QUEUED);
            case PR_OPENED, CANCELLED -> EnumSet.noneOf(JobStatus.class);
        };
    }

    public boolean canMoveTo(JobStatus next) {
        return allowedNext().contains(next);
    }

    /** A terminal job never changes again. The DLQ is not terminal: a person can requeue from it. */
    public boolean isTerminal() {
        return allowedNext().isEmpty();
    }
}
