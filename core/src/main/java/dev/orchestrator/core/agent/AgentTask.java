package dev.orchestrator.core.agent;

import java.util.Objects;

/**
 * What an agent is asked to do. Stage 0 keeps this minimal on purpose;
 * repository targets and acceptance criteria arrive with the stages that need them.
 */
public record AgentTask(String jobId, String title, String description) {

    public AgentTask {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
    }
}
