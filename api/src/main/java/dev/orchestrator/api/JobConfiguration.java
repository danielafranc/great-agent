package dev.orchestrator.api;

import dev.orchestrator.core.job.JobRepository;
import dev.orchestrator.core.job.SubmitJobService;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the framework-free core classes into Spring. The core itself has no Spring annotations. */
@Configuration
class JobConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    SubmitJobService submitJobService(JobRepository jobs, Clock clock,
                                      @Value("${orchestrator.jobs.max-attempts:3}") int maxAttempts) {
        return new SubmitJobService(jobs, clock, maxAttempts);
    }
}
