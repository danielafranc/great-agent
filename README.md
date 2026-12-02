# agent-orchestrator

A distributed orchestrator that takes a user story, runs a coding agent against a target repository
and opens a draft pull request for human review. It is never merged automatically.

The goal of the project is to show how a distributed system behaves when something goes wrong:
idempotent job creation, at-least-once delivery with idempotent effects, retries, dead-letter
handling, worker crash recovery and end-to-end tracing.

> **Status: stage 1 (end-to-end skeleton), in progress.** The api accepts jobs idempotently
> (`POST /jobs`) and a transactional outbox relays them to RabbitMQ. Workers do not consume yet.
> See [docs/adr](docs/adr) for the decisions made so far.

## Layout

| Module | Purpose |
| --- | --- |
| `core` | Domain model and ports (for example `AgentRunner`). No framework dependencies. |
| `api` | REST API that accepts jobs. It validates and records; it never runs agents. |
| `worker` | Consumes jobs from the queue and runs the agent. Scales horizontally. |

## Prerequisites

- JDK 21
- Maven 3.9+
- Docker with the Compose plugin

## Quickstart

```bash
# 1. Start PostgreSQL and RabbitMQ (wait until both are healthy)
docker compose up -d
docker compose ps

# 2. Build and test everything
mvn -B verify

# 3. Run the services (separate terminals)
mvn -pl api spring-boot:run       # http://localhost:8080/actuator/health
mvn -pl worker spring-boot:run    # http://localhost:8081/actuator/health
```

RabbitMQ management UI: http://localhost:15672 (user and password `orchestrator` unless you
override them in `.env`).

If a port is already taken on your machine (for example by a local PostgreSQL or web server), point
the api elsewhere with environment variables:

```bash
DB_URL=jdbc:postgresql://localhost:55432/orchestrator RABBITMQ_PORT=5673 \
  mvn -pl api spring-boot:run -Dspring-boot.run.arguments=--server.port=18080
```

At this stage Compose starts the infrastructure only. The services themselves join the Compose
file in a later stage.

## Tests

The suite never calls a real agent. The agent sits behind the `AgentRunner` port, and tests use
`FakeAgentRunner`, so the full flow runs without spending tokens.
