package dev.orchestrator.api.web;

/** JSON body of POST /jobs. Validation happens in the domain (JobSpec), not here. */
public record SubmitJobRequest(String repoUrl, String baseBranch, String title, String description,
                               String acceptanceCriteria) {
}
