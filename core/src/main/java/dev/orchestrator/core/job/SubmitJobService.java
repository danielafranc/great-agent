package dev.orchestrator.core.job;

import java.time.Clock;
import java.util.Objects;

/**
 * Use case: accept a job exactly once per idempotency key (RF-01, RF-02).
 */
public class SubmitJobService {

    private final JobRepository jobs;
    private final Clock clock;
    private final int maxAttempts;

    public SubmitJobService(JobRepository jobs, Clock clock, int maxAttempts) {
        this.jobs = Objects.requireNonNull(jobs, "jobs");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.maxAttempts = maxAttempts;
    }

    /**
     * Creates the job, or returns the one already created with the same key.
     *
     * <p>Rules:
     * <ol>
     *   <li>If a job with this key exists and has the same spec, return it with created = false.</li>
     *   <li>If it exists with a different spec, throw {@link IdempotencyKeyReusedException}.</li>
     *   <li>Otherwise create it with {@link Job#submit}, using {@code clock.instant()} as "now",
     *       store it with {@link JobRepository#insert} and return it with created = true.</li>
     *   <li>Race: two requests can both see "no job" and both insert. The database lets only one win;
     *       the loser gets {@link DuplicateIdempotencyKeyException}. Handle it by reading the winner
     *       and applying rules 1 and 2 to it.</li>
     * </ol>
     */
    public SubmitResult submit(String idempotencyKey, JobSpec spec) {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(spec, "spec");
        // Fast path: a retry of a request we already accepted.
        var existing = jobs.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), idempotencyKey, spec);
        }

        Job newJob = Job.submit(idempotencyKey, spec, maxAttempts, clock.instant());
        try {
            jobs.insert(newJob);
            return new SubmitResult(newJob, true);
        } catch (DuplicateIdempotencyKeyException e) {
            // Another request with the same key inserted between our lookup and our insert.
            // The unique constraint picked the winner; we answer with it.
            Job winner = jobs.findByIdempotencyKey(idempotencyKey)
                    .orElseThrow(() -> new IllegalStateException("job disappeared after duplicate insert", e));
            return replay(winner, idempotencyKey, spec);
        }
    }

    /** "created" comes from which path we took, never from comparing timestamps. */
    private static SubmitResult replay(Job job, String idempotencyKey, JobSpec spec) {
        if (!job.spec().equals(spec)) {
            throw new IdempotencyKeyReusedException(idempotencyKey);
        }
        return new SubmitResult(job, false);
    }
}
