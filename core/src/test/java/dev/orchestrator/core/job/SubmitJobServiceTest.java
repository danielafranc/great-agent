package dev.orchestrator.core.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** The specification for SubmitJobService. Make these green by implementing submit(). */
class SubmitJobServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-27T10:00:00Z");
    private static final JobSpec SPEC = new JobSpec(
            "https://github.com/daniela/turnos-app", "main",
            "Permitir cancelar un turno",
            "Como paciente quiero cancelar un turno hasta 24 h antes.",
            "- El turno pasa a CANCELADO");

    private final InMemoryJobRepository repo = new InMemoryJobRepository();
    private final SubmitJobService service =
            new SubmitJobService(repo, Clock.fixed(NOW, ZoneOffset.UTC), 3);

    @Test
    void firstSubmissionCreatesAQueuedJob() {
        SubmitResult result = service.submit("story-42", SPEC);

        assertTrue(result.created());
        assertEquals(JobStatus.QUEUED, result.job().status());
        assertEquals(NOW, result.job().createdAt());
        assertEquals(3, result.job().maxAttempts());
        assertEquals(1, repo.size());
        assertEquals(1, repo.events().size(), "the SUBMITTED event is stored with the job");
    }

    @Test
    void sameKeyAndSameSpecReturnsTheOriginalJob() {
        SubmitResult first = service.submit("story-42", SPEC);
        SubmitResult replay = service.submit("story-42", SPEC);

        assertFalse(replay.created());
        assertEquals(first.job().id(), replay.job().id());
        assertEquals(1, repo.size());
        assertEquals(1, repo.insertCalls(), "a replay must not even try to insert");
    }

    @Test
    void differentKeysCreateDifferentJobs() {
        SubmitResult a = service.submit("story-42", SPEC);
        SubmitResult b = service.submit("story-43", SPEC);

        assertTrue(b.created());
        assertFalse(a.job().id().equals(b.job().id()));
        assertEquals(2, repo.size());
    }

    @Test
    void sameKeyWithDifferentSpecIsRejected() {
        service.submit("story-42", SPEC);
        JobSpec other = new JobSpec(SPEC.repoUrl(), SPEC.baseBranch(), "Otro titulo",
                SPEC.description(), SPEC.acceptanceCriteria());

        assertThrows(IdempotencyKeyReusedException.class, () -> service.submit("story-42", other));
        assertEquals(1, repo.size());
    }

    @Test
    void losingAnInsertRaceReturnsTheWinner() {
        Job winner = Job.submit("story-42", SPEC, 3, NOW);
        repo.simulateConcurrentWinner(winner);

        SubmitResult result = service.submit("story-42", SPEC);

        assertFalse(result.created());
        assertEquals(winner.id(), result.job().id());
        assertEquals(1, repo.size());
    }

    @Test
    void losingAnInsertRaceAgainstADifferentSpecIsRejected() {
        JobSpec other = new JobSpec(SPEC.repoUrl(), "develop", SPEC.title(), SPEC.description(),
                SPEC.acceptanceCriteria());
        repo.simulateConcurrentWinner(Job.submit("story-42", other, 3, NOW));

        assertThrows(IdempotencyKeyReusedException.class, () -> service.submit("story-42", SPEC));
    }
}
