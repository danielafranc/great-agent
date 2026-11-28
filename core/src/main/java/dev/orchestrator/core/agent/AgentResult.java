package dev.orchestrator.core.agent;

import java.util.Objects;

/** Outcome of one agent run. */
public record AgentResult(boolean succeeded, String summary) {

    public AgentResult {
        Objects.requireNonNull(summary, "summary");
    }
}
