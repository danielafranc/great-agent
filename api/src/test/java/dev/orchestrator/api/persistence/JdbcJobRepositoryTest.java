package dev.orchestrator.api.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.orchestrator.api.TestcontainersConfiguration;
import dev.orchestrator.core.job.DuplicateIdempotencyKeyException;
import dev.orchestrator.core.job.Job;
import dev.orchestrator.core.job.JobId;
import dev.orchestrator.core.job.JobSpec;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JdbcJobRepositoryTest {

    private static final Instant NOW = Instant.parse("2026-11-27T10:00:00Z");
    private static final JobSpec SPEC = new JobSpec("https://github.com/daniela/turnos-app", "main",
            "Recordatorio por email", "Enviar un email 24 h antes del turno", "- Se envia un email");

    @Autowired JdbcJobRepository repository;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM jobs");
    }

    @Test
    void insertedJobCanBeReadBackByIdAndByKey() {
        Job job = Job.submit("story-9", SPEC, 3, NOW);
        repository.insert(job);

        Job byId = repository.findById(job.id()).orElseThrow();
        Job byKey = repository.findByIdempotencyKey("story-9").orElseThrow();

        assertEquals(job.id(), byKey.id());
        assertEquals(SPEC, byId.spec());
        assertEquals(NOW, byId.createdAt());
        assertEquals(job.status(), byId.status());
    }

    @Test
    void insertStoresTheSubmittedEvent() {
        Job job = Job.submit("story-9", SPEC, 3, NOW);
        repository.insert(job);

        assertEquals("SUBMITTED", jdbc.queryForObject(
                "SELECT type FROM job_events WHERE job_id = ?", String.class, job.id().value()));
    }

    @Test
    void duplicateKeyIsTranslatedToTheDomainException() {
        repository.insert(Job.submit("story-9", SPEC, 3, NOW));

        assertThrows(DuplicateIdempotencyKeyException.class,
                () -> repository.insert(Job.submit("story-9", SPEC, 3, NOW)));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM job_events", Integer.class),
                "the losing insert must not leave events behind");
    }

    @Test
    void unknownJobIsEmpty() {
        assertTrue(repository.findById(JobId.newId()).isEmpty());
        assertTrue(repository.findByIdempotencyKey("nope").isEmpty());
    }
}
