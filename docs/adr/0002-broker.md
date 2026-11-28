# ADR-0002: RabbitMQ as the job queue

- Status: Accepted
- Date: 2026-11-26

## Context

Jobs are units of work handed to exactly one worker at a time, with acknowledgements, retries with
backoff and a dead-letter queue. Delivery is at-least-once, so consumers must be idempotent.

## Decision

Use RabbitMQ for the MVP, running locally through Docker Compose. Azure Service Bus is considered
later, in the cloud stage.

## Alternatives considered

- Kafka: it is a replayable event log, not a work queue. Per-message acknowledgement, delayed
  retries and dead-lettering would have to be built on top of it.
- Azure Service Bus: a good fit semantically, but it ties local development to a cloud account.
- Using PostgreSQL alone as the queue: workable, but it hides the broker-related failure modes this
  project exists to demonstrate.

## Consequences

- Dead-letter exchanges and per-message acknowledgements come built in.
- Messages may be delivered more than once, so every step with an external effect (such as opening
  a pull request) must check first whether it already happened.
