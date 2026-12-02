package dev.orchestrator.api.web;

import dev.orchestrator.core.job.Job;
import dev.orchestrator.core.job.JobSpec;
import dev.orchestrator.core.job.SubmitJobService;
import dev.orchestrator.core.job.SubmitResult;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/jobs")
public class JobController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final int MAX_KEY_LENGTH = 255;

    private final SubmitJobService submitJobService;

    public JobController(SubmitJobService submitJobService) {
        this.submitJobService = submitJobService;
    }

    /**
     * RF-01 and RF-02. A new job answers 202 Accepted: it is recorded, not done. A replay with the
     * same key answers 200 with the same body, so a client that retried after a timeout can tell
     * that nothing new was created.
     */
    @PostMapping
    public ResponseEntity<SubmitJobResponse> submit(
            @RequestHeader(IDEMPOTENCY_KEY) String idempotencyKey,
            @RequestBody SubmitJobRequest request) {
        if (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    IDEMPOTENCY_KEY + " must be between 1 and " + MAX_KEY_LENGTH + " characters");
        }
        JobSpec spec = new JobSpec(request.repoUrl(), request.baseBranch(), request.title(),
                request.description(), request.acceptanceCriteria() == null ? "" : request.acceptanceCriteria());

        SubmitResult result = submitJobService.submit(idempotencyKey, spec);
        Job job = result.job();

        return ResponseEntity.status(result.created() ? HttpStatus.ACCEPTED : HttpStatus.OK)
                .location(URI.create("/jobs/" + job.id()))
                .body(new SubmitJobResponse(job.id().toString(), job.status().name()));
    }
}
