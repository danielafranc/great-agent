package dev.orchestrator.core.job;

import java.util.Objects;

/**
 * Outcome of a submission.
 *
 * @param created true if this call created the job, false if it returned a job created earlier
 *                with the same idempotency key (a replay)
 */
public record SubmitResult(Job job, boolean created) {

    public SubmitResult {
        Objects.requireNonNull(job, "job");
    }
}
