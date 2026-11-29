package dev.orchestrator.api.persistence;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.orchestrator.api.TestcontainersConfiguration;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Checks that the V1 migration applies on a real PostgreSQL and that the database itself guards the
 * invariants. Code can have bugs; constraints are the last line of defence.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JobSchemaTest {

    private static final Timestamp NOW = Timestamp.from(Instant.parse("2026-11-27T10:00:00Z"));

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM jobs");
    }

    private void insertJob(UUID id, String key, String status, String leaseOwner, Timestamp leaseExpiresAt) {
        jdbc.update("""
                INSERT INTO jobs (id, idempotency_key, repo_url, base_branch, title, description,
                                  status, max_attempts, lease_owner, lease_expires_at, created_at, updated_at)
                VALUES (?, ?, 'https://github.com/daniela/turnos-app', 'main', 'Cancelar turno',
                        'Como paciente quiero cancelar un turno', ?, 3, ?, ?, ?, ?)
                """, id, key, status, leaseOwner, leaseExpiresAt, NOW, NOW);
    }

    @Test
    void flywayAppliedV1() {
        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success", Integer.class);
        assertEquals(1, applied);
    }

    @Test
    void sameIdempotencyKeyCannotCreateTwoJobs() {
        insertJob(UUID.randomUUID(), "story-42", "QUEUED", null, null);
        assertThrows(DuplicateKeyException.class,
                () -> insertJob(UUID.randomUUID(), "story-42", "QUEUED", null, null));
    }

    @Test
    void unknownStatusIsRejected() {
        assertThrows(DataIntegrityViolationException.class,
                () -> insertJob(UUID.randomUUID(), "story-1", "DONE", null, null));
    }

    @Test
    void leaseRequiresOwnerAndExpiryTogetherAndOnlyWhileRunning() {
        assertThrows(DataIntegrityViolationException.class,
                () -> insertJob(UUID.randomUUID(), "k1", "RUNNING", "worker-1", null));
        assertThrows(DataIntegrityViolationException.class,
                () -> insertJob(UUID.randomUUID(), "k2", "QUEUED", "worker-1", NOW));
        assertDoesNotThrow(() -> insertJob(UUID.randomUUID(), "k3", "RUNNING", "worker-1", NOW));
    }

    @Test
    void eventsBelongToAnExistingJobAndAreDeletedWithIt() {
        UUID jobId = UUID.randomUUID();
        insertJob(jobId, "story-7", "QUEUED", null, null);
        jdbc.update("""
                INSERT INTO job_events (job_id, type, from_status, to_status, occurred_at)
                VALUES (?, 'SUBMITTED', NULL, 'QUEUED', ?)
                """, jobId, NOW);

        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO job_events (job_id, type, to_status, occurred_at)
                VALUES (?, 'SUBMITTED', 'QUEUED', ?)
                """, UUID.randomUUID(), NOW));

        jdbc.update("DELETE FROM jobs WHERE id = ?", jobId);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM job_events", Integer.class));
    }
}
