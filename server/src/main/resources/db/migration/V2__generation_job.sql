CREATE TABLE generation_job (
    id text PRIMARY KEY,
    operation text NOT NULL,
    subject_id text NOT NULL,
    subject_version text NOT NULL,
    fingerprint text NOT NULL,
    input jsonb NOT NULL,
    result jsonb,
    status text NOT NULL CHECK (status IN ('queued', 'running', 'succeeded', 'failed', 'cancelled', 'stale')),
    phase text NOT NULL DEFAULT '',
    error text NOT NULL DEFAULT '',
    attempts integer NOT NULL DEFAULT 0,
    lease_token text,
    lease_until timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX generation_job_active_fingerprint ON generation_job (fingerprint)
    WHERE status IN ('queued', 'running', 'succeeded');
CREATE INDEX generation_job_queue ON generation_job (created_at) WHERE status = 'queued';
CREATE INDEX generation_job_lease ON generation_job (lease_until) WHERE status = 'running';

CREATE TABLE generation_request (
    idempotency_key text PRIMARY KEY,
    fingerprint text NOT NULL,
    job_id text NOT NULL REFERENCES generation_job(id) ON DELETE CASCADE
);
