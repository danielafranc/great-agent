package dev.orchestrator.core.job;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The job aggregate. Every state change goes through a method here, which checks the transition,
 * updates the fields and records a {@link JobEvent}. Persistence code saves the job and drains the
 * events in the same transaction, so state and history can never disagree.
 *
 * <p>The lease (RF-04) says which worker owns the job and until when. If the worker dies, the lease
 * expires and the job can be handed to someone else.
 */
public final class Job {

    private final JobId id;
    private final String idempotencyKey;
    private final JobSpec spec;
    private final int maxAttempts;
    private final Instant createdAt;

    private JobStatus status;
    private int attempts;
    private String leaseOwner;
    private Instant leaseExpiresAt;
    private Instant updatedAt;
    private final long version;

    private final List<JobEvent> pendingEvents = new ArrayList<>();

    private Job(JobId id, String idempotencyKey, JobSpec spec, int maxAttempts, Instant createdAt,
                JobStatus status, int attempts, String leaseOwner, Instant leaseExpiresAt,
                Instant updatedAt, long version) {
        this.id = Objects.requireNonNull(id, "id");
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        this.spec = Objects.requireNonNull(spec, "spec");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.status = Objects.requireNonNull(status, "status");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        if (idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey must not be blank");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1");
        }
        this.maxAttempts = maxAttempts;
        this.attempts = attempts;
        this.leaseOwner = leaseOwner;
        this.leaseExpiresAt = leaseExpiresAt;
        this.version = version;
    }

    /** Creates a brand-new job in QUEUED and records the SUBMITTED event. */
    public static Job submit(String idempotencyKey, JobSpec spec, int maxAttempts, Instant now) {
        Job job = new Job(JobId.newId(), idempotencyKey, spec, maxAttempts, now, JobStatus.QUEUED,
                0, null, null, now, 0);
              JobEvent jobEvent = new JobEvent(job.id, JobEventType.SUBMITTED, null, JobStatus.QUEUED, null, now);
        job.pendingEvents.add(jobEvent);
        return job;
    }

    /** Rebuilds a job loaded from storage. It records no events because nothing changed. */
    public static Job restore(JobId id, String idempotencyKey, JobSpec spec, int maxAttempts,
                              Instant createdAt, JobStatus status, int attempts, String leaseOwner,
                              Instant leaseExpiresAt, Instant updatedAt, long version) {
        return new Job(id, idempotencyKey, spec, maxAttempts, createdAt, status, attempts, leaseOwner,
                leaseExpiresAt, updatedAt, version);
    }

    /** A worker takes the lease and starts a new attempt. */
    public void startAttempt(String workerId, Instant leaseExpiresAt, Instant now) {
        Objects.requireNonNull(workerId, "workerId");
        Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt");
        if (!leaseExpiresAt.isAfter(now)) {
            throw new IllegalArgumentException("lease must expire in the future");
        }
        move(JobStatus.RUNNING, JobEventType.ATTEMPT_STARTED, "worker " + workerId, now);
        attempts++;
        leaseOwner = workerId;
        this.leaseExpiresAt = leaseExpiresAt;
    }

    public void markPrOpened(String prUrl, Instant now) {
        move(JobStatus.PR_OPENED, JobEventType.PR_OPENED, prUrl, now);
        releaseLease();
    }

    public void failAttempt(String reason, Instant now) {
        move(JobStatus.FAILED_ATTEMPT, JobEventType.ATTEMPT_FAILED, reason, now);
        releaseLease();
    }

    /** True when a failed attempt may be retried instead of going to the DLQ (RF-08). */
    public boolean hasAttemptsLeft() {
        return attempts < maxAttempts;
    }

    /** Puts the job back in the queue after a failed attempt or from the DLQ (RF-08, RF-11). */
    public void requeue(String reason, Instant now) {
        if (status == JobStatus.FAILED_ATTEMPT && !hasAttemptsLeft()) {
            throw new IllegalStateException("job " + id + " has no attempts left; dead-letter it instead");
        }
        boolean fromDeadLetter = status == JobStatus.DEAD_LETTERED;
        move(JobStatus.QUEUED, JobEventType.REQUEUED, reason, now);
        if (fromDeadLetter) {
            attempts = 0; // a manual requeue from the DLQ grants a fresh retry budget
        }
    }

    public void deadLetter(String reason, Instant now) {
        move(JobStatus.DEAD_LETTERED, JobEventType.DEAD_LETTERED, reason, now);
    }

    public void cancel(String reason, Instant now) {
        move(JobStatus.CANCELLED, JobEventType.CANCELLED, reason, now);
        releaseLease();
    }

    /** True if the current lease has run out, meaning its worker is presumed dead (RF-10). */
    public boolean isLeaseExpired(Instant now) {
        return status == JobStatus.RUNNING && leaseExpiresAt != null && !leaseExpiresAt.isAfter(now);
    }

    /** Returns and clears the events recorded since the last call, for persistence to write. */
    public List<JobEvent> drainEvents() {
        List<JobEvent> events = List.copyOf(pendingEvents);
        pendingEvents.clear();
        return events;
    }

    private void move(JobStatus next, JobEventType type, String detail, Instant now) {
        if (!status.canMoveTo(next)) {
            throw new IllegalJobTransitionException(id, status, next);
        }
        pendingEvents.add(new JobEvent(id, type, status, next, detail, now));
        status = next;
        updatedAt = now;
    }

    private void releaseLease() {
        leaseOwner = null;
        leaseExpiresAt = null;
    }

    public JobId id() { return id; }
    public String idempotencyKey() { return idempotencyKey; }
    public JobSpec spec() { return spec; }
    public int maxAttempts() { return maxAttempts; }
    public Instant createdAt() { return createdAt; }
    public JobStatus status() { return status; }
    public int attempts() { return attempts; }
    public String leaseOwner() { return leaseOwner; }
    public Instant leaseExpiresAt() { return leaseExpiresAt; }
    public Instant updatedAt() { return updatedAt; }
    /** Optimistic-locking version as read from storage; the repository bumps it on every update. */
    public long version() { return version; }
}
