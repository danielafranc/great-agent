package dev.orchestrator.core.job;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Test double for {@link JobRepository}. It enforces the unique key just like PostgreSQL does. */
class InMemoryJobRepository implements JobRepository {

    private final Map<JobId, Job> byId = new LinkedHashMap<>();
    private final List<JobEvent> events = new ArrayList<>();
    private int insertCalls;
    private boolean hideNextLookup;

    @Override
    public Optional<Job> findById(JobId id) {
        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public Optional<Job> findByIdempotencyKey(String idempotencyKey) {
        if (hideNextLookup) {
            hideNextLookup = false;
            return Optional.empty();
        }
        return byId.values().stream().filter(j -> j.idempotencyKey().equals(idempotencyKey)).findFirst();
    }

    @Override
    public void insert(Job job) {
        insertCalls++;
        if (byId.values().stream().anyMatch(j -> j.idempotencyKey().equals(job.idempotencyKey()))) {
            throw new DuplicateIdempotencyKeyException(job.idempotencyKey(), null);
        }
        byId.put(job.id(), job);
        events.addAll(job.drainEvents());
    }

    /**
     * Simulates a concurrent request that inserted {@code winner} right after our lookup ran:
     * the next lookup sees nothing, but the following insert hits the unique key.
     */
    void simulateConcurrentWinner(Job winner) {
        insert(winner);
        insertCalls--;
        hideNextLookup = true;
    }

    int size() { return byId.size(); }
    int insertCalls() { return insertCalls; }
    List<JobEvent> events() { return events; }
}
