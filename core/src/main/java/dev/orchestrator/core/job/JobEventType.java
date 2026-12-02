package dev.orchestrator.core.job;

public enum JobEventType {
    SUBMITTED,
    ATTEMPT_STARTED,
    PR_OPENED,
    ATTEMPT_FAILED,
    REQUEUED,
    DEAD_LETTERED,
    CANCELLED
}
