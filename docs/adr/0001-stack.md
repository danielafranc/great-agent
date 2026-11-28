# ADR-0001: Java 21, Spring Boot 4.1 and Maven

- Status: Accepted
- Date: 2026-11-26

## Context

The system is a set of independently deployable services (API, workers) that share a small domain
library. We need mature support for messaging, metrics and distributed tracing, and a stack the
author can defend in depth.

## Decision

Java 21 (LTS) with Spring Boot 4.1 and Maven, as a multi-module monorepo: `core` (domain and ports,
no framework), `api` and `worker`.

## Alternatives considered

- .NET: equally capable, but the Java ecosystem around Micrometer and the OpenTelemetry Java agent
  fits the observability goals well and matches the author's chosen portfolio stack.
- Spring Boot 3.5: its open-source support ended on 30 June 2026, so starting a new project on it
  would mean starting on an unsupported line.
- Separate repositories per service: more overhead for one author, with no benefit at this size.

## Consequences

- `core` stays free of framework code, which keeps domain tests fast.
- The agent sits behind the `AgentRunner` port in `core`, so the whole flow can be tested with a
  fake agent and no token spend.
