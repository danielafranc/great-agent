# ADR-0004: Polling outbox relay with SKIP LOCKED and publisher confirms

- Status: Accepted
- Date: 2026-12-02

## Context

ADR-0003 puts each job message in an `outbox` table, in the same transaction as the job. Something
has to move those rows to RabbitMQ without losing any, without blocking job creation, and while
more than one api instance may be running.

## Decision

A relay inside the api polls the outbox on a fixed delay. Each run is one database transaction:

1. Lock up to `batch-size` pending rows, oldest first, with `FOR UPDATE SKIP LOCKED`.
2. Publish each row to the `orchestrator.jobs` exchange and wait for the broker's publisher confirm.
3. Stamp `published_at` on the row. On the first failure, record `attempts` and `last_error` on that
   row and stop the batch, so later messages do not overtake it.
4. Commit.

Messages are thin: they carry the job id and a unique `messageId`, never the job contents. Which
events produce a message is decided in `core` (`JobMessages.forEvent`): every move into `QUEUED`.

## Alternatives considered

- Change data capture (Debezium reading the PostgreSQL WAL): no polling delay and no extra queries,
  but it adds Kafka Connect or a Debezium server to the stack. That is too much infrastructure for
  the MVP, and it would hide the logic this project wants to show.
- Publishing from the request thread right after commit, with the outbox only as a fallback: lower
  latency, but two publishing paths double the code to reason about under failure.
- `LISTEN/NOTIFY` to wake the relay: lowers latency, but notifications are lost while no listener is
  connected, so polling would still be needed. It can be added later as an optimisation.
- Fire-and-forget publishing without confirms: faster, but a message dropped by the broker would be
  marked as published and lost for good.

## Consequences

- Delivery is at-least-once. A crash between publishing and commit republishes the batch, so the
  worker (F05) must drop duplicates by `messageId` or by checking the job state in PostgreSQL.
- `SKIP LOCKED` lets several api replicas relay in parallel without publishing the same row twice
  in the normal, crash-free case.
- Waiting for one confirm per message caps throughput at roughly one broker round trip per message.
  That is plenty for jobs that take minutes; batching confirms is the upgrade path if F20 shows a need.
- Latency from commit to queue is at most the poll interval (0.5 s by default) when idle.
- Published rows stay in the table. A cleanup job that deletes old published rows is future work.
- A message routed to no queue is still confirmed by the broker. The api declares the exchange,
  queue and binding at startup to prevent that, and returned-message handling can be added later.
