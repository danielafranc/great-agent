-- F04: transactional outbox (ADR-0003, ADR-0004).
-- A row is written in the same transaction as the state change it announces. The relay publishes
-- pending rows to RabbitMQ and stamps published_at. Delivery is at-least-once: a row can be
-- published more than once if the relay crashes after publishing but before committing.

CREATE TABLE outbox (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Stable, unique message id. Consumers use it to drop duplicates.
    message_id     UUID         NOT NULL,
    aggregate_id   UUID         NOT NULL,
    type           VARCHAR(64)  NOT NULL,
    payload        JSONB        NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL,
    published_at   TIMESTAMPTZ,
    -- Failed publish attempts, for observability and to spot a message that never goes out.
    attempts       INTEGER      NOT NULL DEFAULT 0,
    last_error     TEXT,

    CONSTRAINT uq_outbox_message_id UNIQUE (message_id),
    CONSTRAINT ck_outbox_attempts CHECK (attempts >= 0)
);

-- The relay only ever reads pending rows, oldest first. A partial index keeps that scan small
-- even when the table holds millions of published rows.
CREATE INDEX ix_outbox_pending ON outbox (id) WHERE published_at IS NULL;
