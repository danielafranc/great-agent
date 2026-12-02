package dev.orchestrator.core.job;

/** Thrown by a {@link JobRepository} when the unique idempotency key constraint rejects an insert. */
public class DuplicateIdempotencyKeyException extends RuntimeException {

    public DuplicateIdempotencyKeyException(String idempotencyKey, Throwable cause) {
        super("a job with idempotency key '" + idempotencyKey + "' already exists", cause);
    }
}
