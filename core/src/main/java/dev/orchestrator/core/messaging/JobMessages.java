package dev.orchestrator.core.messaging;

import dev.orchestrator.core.job.JobEvent;
import dev.orchestrator.core.job.JobStatus;
import java.util.Optional;
import java.util.UUID;

/**
 * The messaging contract between the api (producer) and the worker (consumer). Both modules read the
 * names from here, so they cannot drift apart.
 *
 * <p>Messages are deliberately thin: they carry only the job id. PostgreSQL is the source of truth,
 * so the worker always reads the current job state instead of trusting a possibly stale copy.
 */
public final class JobMessages {

    /** Durable direct exchange that receives every job message. */
    public static final String EXCHANGE = "orchestrator.jobs";
    /** Durable queue the workers consume from (F05). */
    public static final String QUEUED_QUEUE = "orchestrator.jobs.queued";

    public static final String JOB_QUEUED = "JobQueued";
    public static final String JOB_QUEUED_ROUTING_KEY = "job.queued";

    private JobMessages() {
    }

    /**
     * Returns the outbox message a job event must produce, if any. Every move into QUEUED (the first
     * submission and, later, retries and manual requeues) needs a worker to pick the job up.
     */
    public static Optional<OutboxMessage> forEvent(JobEvent event) {
        if (event.to() != JobStatus.QUEUED) {
            return Optional.empty();
        }
        UUID jobId = event.jobId().value();
        return Optional.of(new OutboxMessage(UUID.randomUUID(), jobId, JOB_QUEUED,
                jobQueuedPayload(jobId), event.occurredAt()));
    }

    /** Routing key for a message type. Unknown types are a programming error, so they fail loudly. */
    public static String routingKeyFor(String type) {
        if (JOB_QUEUED.equals(type)) {
            return JOB_QUEUED_ROUTING_KEY;
        }
        throw new IllegalArgumentException("unknown message type: " + type);
    }

    // A UUID only contains hex digits and dashes, so no JSON escaping is needed here.
    static String jobQueuedPayload(UUID jobId) {
        return "{\"jobId\":\"" + jobId + "\"}";
    }
}
