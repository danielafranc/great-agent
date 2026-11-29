package dev.orchestrator.core.job;

import java.util.Objects;

/**
 * What the submitter asked for (RF-01). It is immutable: retries and requeues never change the request.
 */
public record JobSpec(String repoUrl, String baseBranch, String title, String description,
                      String acceptanceCriteria) {

    public JobSpec {
        requireText(repoUrl, "repoUrl");
        requireText(baseBranch, "baseBranch");
        requireText(title, "title");
        requireText(description, "description");
        Objects.requireNonNull(acceptanceCriteria, "acceptanceCriteria");
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required and must not be blank");
        }
    }
}
