package dev.orchestrator.core.job;

/**
 * The client sent an idempotency key that already belongs to a job with a different request.
 * That is a client bug, not a retry, so the API answers 422 instead of silently returning the old job.
 */
public class IdempotencyKeyReusedException extends RuntimeException {

    public IdempotencyKeyReusedException(String idempotencyKey) {
        super("idempotency key '" + idempotencyKey + "' was already used for a different job request");
    }
}
