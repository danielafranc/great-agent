package dev.orchestrator.core.agent;

/** Deterministic agent for tests: always succeeds and never touches the network. */
public class FakeAgentRunner implements AgentRunner {

    @Override
    public AgentResult run(AgentTask task) {
        return new AgentResult(true, "fake agent completed job " + task.jobId() + ": " + task.title());
    }
}
