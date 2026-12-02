package dev.orchestrator.core.job;

import java.util.Optional;

/**
 * Port for storing jobs. The core only knows this interface; the api module provides a PostgreSQL
 * implementation and tests use an in-memory one. This is the "ports and adapters" idea: the domain
 * never depends on the database.
 */
public interface JobRepository {

    Optional<Job> findById(JobId id);

    Optional<Job> findByIdempotencyKey(String idempotencyKey);

    /**
     * Stores a new job together with its pending events, atomically.
     *
     * @throws DuplicateIdempotencyKeyException if another job already uses the same idempotency key.
     *         This can happen even after {@link #findByIdempotencyKey} returned empty, when two
     *         requests with the same key race each other.
     */
    void insert(Job job);
}
