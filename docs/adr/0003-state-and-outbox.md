# ADR-0003: PostgreSQL as source of truth, with a transactional outbox

- Status: Accepted
- Date: 2026-11-26

## Context

A job must never exist without its queue message, nor a message without its job. Writing to the
database and publishing to the broker are two separate operations that cannot share a transaction.

## Decision

PostgreSQL holds the job state and history. When a job is created, the job row and an outbox row are
written in the same transaction. A relay publishes pending outbox rows to RabbitMQ.

## Alternatives considered

- Publish directly after the database commit: a crash between the two steps loses the message.
- Publish first, then write to the database: a crash between the two steps creates a message for a
  job that does not exist.
- Distributed transactions across the database and the broker: heavy, and poorly supported by the
  chosen broker.

## Consequences

- Creating a job is atomic, and the relay can safely retry publishing.
- Messages can be published more than once, which is consistent with at-least-once delivery
  (ADR-0002) and handled by idempotent consumers.
