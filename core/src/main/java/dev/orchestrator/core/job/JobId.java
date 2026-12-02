package dev.orchestrator.core.job;

import java.util.Objects;
import java.util.UUID;

/** Typed identifier, so a job id can never be confused with any other UUID or string. */
public record JobId(UUID value) {

    public JobId {
        Objects.requireNonNull(value, "value");
    }

    public static JobId newId() {
        return new JobId(UUID.randomUUID());
    }

    public static JobId of(String value) {
        return new JobId(UUID.fromString(value));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
