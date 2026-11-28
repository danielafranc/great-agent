package dev.orchestrator.core.agent;

/**
 * Port for whatever actually does the work (a real LLM agent, or a fake in tests).
 * The rest of the system depends only on this interface, so the whole flow can be
 * tested without spending tokens (see ADR-0001, requirement RNF-08).
 */
public interface AgentRunner {

    AgentResult run(AgentTask task);
}
