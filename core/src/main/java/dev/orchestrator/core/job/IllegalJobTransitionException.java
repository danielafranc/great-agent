package dev.orchestrator.core.job;

public class IllegalJobTransitionException extends RuntimeException {

    public IllegalJobTransitionException(JobId jobId, JobStatus from, JobStatus to) {
        super("job " + jobId + " cannot move from " + from + " to " + to);
    }
}
