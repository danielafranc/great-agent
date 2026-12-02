package dev.orchestrator.core.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.orchestrator.core.job.Job;
import dev.orchestrator.core.job.JobEvent;
import dev.orchestrator.core.job.JobSpec;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class JobMessagesTest {

    private static final Instant T0 = Instant.parse("2026-12-01T09:00:00Z");
    private static final JobSpec SPEC = new JobSpec("https://github.com/daniela/turnos-app", "main",
            "Agenda semanal del profesional", "Como profesional quiero ver mi agenda de la semana", "");

    @Test
    void submittedJobProducesOneJobQueuedMessage() {
        Job job = Job.submit("story-12", SPEC, 3, T0);
        JobEvent submitted = job.drainEvents().get(0);

        OutboxMessage message = JobMessages.forEvent(submitted).orElseThrow();

        assertEquals(JobMessages.JOB_QUEUED, message.type());
        assertEquals(job.id().value(), message.aggregateId());
        assertEquals("{\"jobId\":\"" + job.id() + "\"}", message.payload());
        assertEquals(T0, message.createdAt());
    }

    @Test
    void requeueAfterAFailedAttemptAlsoProducesAMessage() {
        Job job = Job.submit("story-12", SPEC, 3, T0);
        job.startAttempt("worker-1", T0.plusSeconds(60), T0);
        job.failAttempt("tests failed", T0.plusSeconds(5));
        job.requeue("retry", T0.plusSeconds(10));

        List<OutboxMessage> messages = job.drainEvents().stream()
                .flatMap(e -> JobMessages.forEvent(e).stream()).toList();

        assertEquals(2, messages.size(), "submission and requeue each need a worker");
        assertNotEquals(messages.get(0).messageId(), messages.get(1).messageId());
    }

    @Test
    void eventsThatDoNotQueueTheJobProduceNothing() {
        Job job = Job.submit("story-12", SPEC, 3, T0);
        job.drainEvents();
        job.startAttempt("worker-1", T0.plusSeconds(60), T0);
        job.cancel("not needed", T0.plusSeconds(1));

        assertTrue(job.drainEvents().stream().allMatch(e -> JobMessages.forEvent(e).isEmpty()));
    }

    @Test
    void routingKeyIsKnownOnlyForKnownTypes() {
        assertEquals("job.queued", JobMessages.routingKeyFor(JobMessages.JOB_QUEUED));
        assertThrows(IllegalArgumentException.class, () -> JobMessages.routingKeyFor("Unknown"));
    }
}
