package dev.orchestrator.core.agent;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FakeAgentRunnerTest {

    private final AgentRunner runner = new FakeAgentRunner();

    @Test
    void succeedsAndMentionsTheJob() {
        AgentResult result = runner.run(new AgentTask("job-1", "Add booking form", "Create the form"));

        assertTrue(result.succeeded());
        assertTrue(result.summary().contains("job-1"));
    }

    @Test
    void taskRejectsMissingFields() {
        assertThrows(NullPointerException.class, () -> new AgentTask(null, "title", "description"));
    }
}
