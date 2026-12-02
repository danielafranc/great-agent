-- F02: jobs and their append-only history (RF-03, RF-04).
-- Never edit this file after it has been applied anywhere; add a new V<n>__ migration instead.

CREATE TABLE jobs (
    id                  UUID         PRIMARY KEY,
    -- RF-02: the same key must never create a second job. The database enforces it, not only the code.
    idempotency_key     VARCHAR(255) NOT NULL,
    repo_url            TEXT         NOT NULL,
    base_branch         VARCHAR(255) NOT NULL,
    title               VARCHAR(500) NOT NULL,
    description         TEXT         NOT NULL,
    acceptance_criteria TEXT         NOT NULL DEFAULT '',
    status              VARCHAR(32)  NOT NULL,
    attempts            INTEGER      NOT NULL DEFAULT 0,
    max_attempts        INTEGER      NOT NULL,
    -- RF-04: which worker holds the job and until when. Both are null when nobody holds it.
    lease_owner         VARCHAR(255),
    lease_expires_at    TIMESTAMPTZ,
    -- Optimistic locking: an UPDATE ... WHERE version = ? that touches 0 rows lost a race.
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ  NOT NULL,
    updated_at          TIMESTAMPTZ  NOT NULL,

    CONSTRAINT uq_jobs_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT ck_jobs_status CHECK (status IN
        ('QUEUED', 'RUNNING', 'FAILED_ATTEMPT', 'PR_OPENED', 'DEAD_LETTERED', 'CANCELLED')),
    CONSTRAINT ck_jobs_attempts CHECK (attempts >= 0 AND max_attempts >= 1),
    CONSTRAINT ck_jobs_lease_pair CHECK ((lease_owner IS NULL) = (lease_expires_at IS NULL)),
    CONSTRAINT ck_jobs_lease_only_when_running CHECK (lease_owner IS NULL OR status = 'RUNNING')
);

-- Lets the lease reaper find running jobs whose lease has run out without scanning every job.
CREATE INDEX ix_jobs_running_lease ON jobs (lease_expires_at) WHERE status = 'RUNNING';
CREATE INDEX ix_jobs_status ON jobs (status);

CREATE TABLE job_events (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_id      UUID         NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    type        VARCHAR(32)  NOT NULL,
    from_status VARCHAR(32),
    to_status   VARCHAR(32)  NOT NULL,
    detail      TEXT,
    occurred_at TIMESTAMPTZ  NOT NULL
);

-- The history endpoint reads all events of one job in order.
CREATE INDEX ix_job_events_job_id ON job_events (job_id, occurred_at, id);
