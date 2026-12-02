package dev.orchestrator.core.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class JobTest {

    private static final Instant T0 = Instant.parse("2026-11-27T10:00:00Z");
    private static final JobSpec SPEC = new JobSpec(
            "https://github.com/daniela/turnos-app", "main",
            "Permitir cancelar un turno",
            "Como paciente quiero cancelar un turno hasta 24 h antes.",
            "- El turno pasa a CANCELADO\n- No se puede cancelar con menos de 24 h");

    private static Job newJob(int maxAttempts) {
        return Job.submit("story-42", SPEC, maxAttempts, T0);
    }

    @Test
    void submitStartsQueuedAndRecordsSubmittedEvent() {
        Job job = newJob(3);

        assertEquals(JobStatus.QUEUED, job.status());
        assertEquals(0, job.attempts());
        List<JobEvent> events = job.drainEvents();
        assertEquals(1, events.size());
        assertEquals(JobEventType.SUBMITTED, events.get(0).type());
        assertNull(events.get(0).from());
        assertTrue(job.drainEvents().isEmpty(), "drain clears pending events");
    }

    @Test
    void happyPathEndsWithPrOpenedAndReleasesLease() {
        Job job = newJob(3);
        job.startAttempt("worker-1", T0.plusSeconds(60), T0);

        assertEquals(JobStatus.RUNNING, job.status());
        assertEquals(1, job.attempts());
        assertEquals("worker-1", job.leaseOwner());

        job.markPrOpened("https://github.com/daniela/turnos-app/pull/7", T0.plusSeconds(30));

        assertEquals(JobStatus.PR_OPENED, job.status());
        assertNull(job.leaseOwner());
        assertNull(job.leaseExpiresAt());
        assertTrue(job.status().isTerminal());
        assertEquals(List.of(JobEventType.SUBMITTED, JobEventType.ATTEMPT_STARTED, JobEventType.PR_OPENED),
                job.drainEvents().stream().map(JobEvent::type).toList());
    }

    @Test
    void failedAttemptCanBeRetriedUntilBudgetIsSpentThenGoesToDlq() {
        Job job = newJob(2);

        job.startAttempt("worker-1", T0.plusSeconds(60), T0);
        job.failAttempt("tests failed", T0.plusSeconds(10));
        assertTrue(job.hasAttemptsLeft());
        job.requeue("retry with backoff", T0.plusSeconds(20));

        job.startAttempt("worker-2", T0.plusSeconds(90), T0.plusSeconds(30));
        job.failAttempt("timeout", T0.plusSeconds(40));
        assertFalse(job.hasAttemptsLeft());
        assertThrows(IllegalStateException.class, () -> job.requeue("one more", T0.plusSeconds(50)));

        job.deadLetter("max attempts reached", T0.plusSeconds(50));
        assertEquals(JobStatus.DEAD_LETTERED, job.status());
    }

    @Test
    void manualRequeueFromDlqResetsAttempts() {
        Job job = newJob(1);
        job.startAttempt("worker-1", T0.plusSeconds(60), T0);
        job.failAttempt("agent error", T0.plusSeconds(5));
        job.deadLetter("max attempts reached", T0.plusSeconds(6));

        job.requeue("requeued by Daniela", T0.plusSeconds(100));

        assertEquals(JobStatus.QUEUED, job.status());
        assertEquals(0, job.attempts());
    }

    @Test
    void cancelledJobCannotBeStarted() {
        Job job = newJob(3);
        job.cancel("not needed anymore", T0);

        IllegalJobTransitionException error = assertThrows(IllegalJobTransitionException.class,
                () -> job.startAttempt("worker-1", T0.plusSeconds(60), T0));
        assertTrue(error.getMessage().contains("CANCELLED to RUNNING"));
    }

    @Test
    void prCannotBeOpenedForAJobThatIsNotRunning() {
        Job job = newJob(3);
        assertThrows(IllegalJobTransitionException.class,
                () -> job.markPrOpened("https://github.com/daniela/turnos-app/pull/8", T0));
    }

    @Test
    void leaseExpiresOnlyWhileRunning() {
        Job job = newJob(3);
        Instant leaseEnd = T0.plus(Duration.ofMinutes(5));
        job.startAttempt("worker-1", leaseEnd, T0);

        assertFalse(job.isLeaseExpired(T0.plusSeconds(60)));
        assertTrue(job.isLeaseExpired(leaseEnd));
    }

    @Test
    void leaseMustExpireInTheFuture() {
        Job job = newJob(3);
        assertThrows(IllegalArgumentException.class, () -> job.startAttempt("worker-1", T0, T0));
    }

    @Test
    void blankFieldsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> Job.submit(" ", SPEC, 3, T0));
        assertThrows(IllegalArgumentException.class, () -> Job.submit("k", SPEC, 0, T0));
        assertThrows(IllegalArgumentException.class,
                () -> new JobSpec("https://github.com/daniela/turnos-app", "", "t", "d", ""));
    }

    @Test
    void terminalStatesAreExactlyPrOpenedAndCancelled() {
        for (JobStatus status : JobStatus.values()) {
            boolean expected = status == JobStatus.PR_OPENED || status == JobStatus.CANCELLED;
            assertEquals(expected, status.isTerminal(), status.name());
        }
    }

    @Test
    void openedJobCannotBeCanceled() {
        Job job = newJob(3);
        job.startAttempt("worker-1", T0.plusSeconds(60), T0);
        job.markPrOpened("https://github.com/daniela/turnos-app/pull/8", T0.plusSeconds(10));

        assertThrows(IllegalJobTransitionException.class,
                () -> job.cancel("not needed anymore", T0.plusSeconds(20)));
        assertEquals(JobStatus.PR_OPENED, job.status());
    }
}
