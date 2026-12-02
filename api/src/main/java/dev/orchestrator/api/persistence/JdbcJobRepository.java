package dev.orchestrator.api.persistence;

import dev.orchestrator.api.outbox.JdbcOutbox;
import dev.orchestrator.core.job.DuplicateIdempotencyKeyException;
import dev.orchestrator.core.job.Job;
import dev.orchestrator.core.job.JobEvent;
import dev.orchestrator.core.job.JobId;
import dev.orchestrator.core.job.JobRepository;
import dev.orchestrator.core.job.JobSpec;
import dev.orchestrator.core.job.JobStatus;
import dev.orchestrator.core.messaging.JobMessages;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** PostgreSQL adapter for the {@link JobRepository} port, written with plain SQL on purpose. */
@Repository
public class JdbcJobRepository implements JobRepository {

    private static final String SELECT_JOB = """
            SELECT id, idempotency_key, repo_url, base_branch, title, description, acceptance_criteria,
                   status, attempts, max_attempts, lease_owner, lease_expires_at, version,
                   created_at, updated_at
            FROM jobs
            """;

    private final JdbcTemplate jdbc;
    private final JdbcOutbox outbox;

    public JdbcJobRepository(JdbcTemplate jdbc, JdbcOutbox outbox) {
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    @Override
    public Optional<Job> findById(JobId id) {
        return first(jdbc.query(SELECT_JOB + " WHERE id = ?", this::mapJob, id.value()));
    }

    @Override
    public Optional<Job> findByIdempotencyKey(String idempotencyKey) {
        return first(jdbc.query(SELECT_JOB + " WHERE idempotency_key = ?", this::mapJob, idempotencyKey));
    }

    /** The job row, its events and its outbox messages commit together or not at all. */
    @Override
    @Transactional
    public void insert(Job job) {
        JobSpec spec = job.spec();
        try {
            jdbc.update("""
                    INSERT INTO jobs (id, idempotency_key, repo_url, base_branch, title, description,
                                      acceptance_criteria, status, attempts, max_attempts, lease_owner,
                                      lease_expires_at, version, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    job.id().value(), job.idempotencyKey(), spec.repoUrl(), spec.baseBranch(), spec.title(),
                    spec.description(), spec.acceptanceCriteria(), job.status().name(), job.attempts(),
                    job.maxAttempts(), job.leaseOwner(), ts(job.leaseExpiresAt()), job.version(),
                    ts(job.createdAt()), ts(job.updatedAt()));
        } catch (DuplicateKeyException e) {
            // Translate the database error into the domain language, so the core never sees SQL types.
            throw new DuplicateIdempotencyKeyException(job.idempotencyKey(), e);
        }
        for (JobEvent event : job.drainEvents()) {
            jdbc.update("""
                    INSERT INTO job_events (job_id, type, from_status, to_status, detail, occurred_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """,
                    event.jobId().value(), event.type().name(),
                    event.from() == null ? null : event.from().name(), event.to().name(),
                    event.detail(), ts(event.occurredAt()));
            // Same transaction as the job row: a job never exists without its message (ADR-0003).
            JobMessages.forEvent(event).ifPresent(outbox::append);
        }
    }

    private Job mapJob(ResultSet rs, int rowNum) throws SQLException {
        JobSpec spec = new JobSpec(rs.getString("repo_url"), rs.getString("base_branch"),
                rs.getString("title"), rs.getString("description"), rs.getString("acceptance_criteria"));
        return Job.restore(
                new JobId(rs.getObject("id", UUID.class)),
                rs.getString("idempotency_key"),
                spec,
                rs.getInt("max_attempts"),
                instant(rs.getTimestamp("created_at")),
                JobStatus.valueOf(rs.getString("status")),
                rs.getInt("attempts"),
                rs.getString("lease_owner"),
                instant(rs.getTimestamp("lease_expires_at")),
                instant(rs.getTimestamp("updated_at")),
                rs.getLong("version"));
    }

    private static <T> Optional<T> first(List<T> rows) {
        return rows.stream().findFirst();
    }

    private static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
