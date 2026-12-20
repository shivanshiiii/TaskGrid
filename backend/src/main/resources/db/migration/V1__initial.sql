CREATE TABLE users (
 id UUID PRIMARY KEY, email VARCHAR(254) UNIQUE NOT NULL, password_hash VARCHAR(100) NOT NULL,
 role VARCHAR(10) NOT NULL CHECK(role IN ('USER','ADMIN')), created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE workers (
 id UUID PRIMARY KEY, hostname TEXT NOT NULL, capacity INT NOT NULL CHECK(capacity BETWEEN 1 AND 64),
 registered_at TIMESTAMPTZ NOT NULL DEFAULT now(), heartbeat_at TIMESTAMPTZ NOT NULL DEFAULT now(), status TEXT NOT NULL DEFAULT 'ACTIVE',
 completed BIGINT NOT NULL DEFAULT 0, failed BIGINT NOT NULL DEFAULT 0
);
CREATE TABLE tasks (
 id UUID PRIMARY KEY, owner_id UUID NOT NULL REFERENCES users(id), name VARCHAR(120) NOT NULL, description VARCHAR(1000) NOT NULL DEFAULT '',
 type VARCHAR(40) NOT NULL, payload JSONB NOT NULL, priority INT NOT NULL CHECK(priority BETWEEN 1 AND 10),
 status VARCHAR(20) NOT NULL CHECK(status IN ('PENDING','SCHEDULED','QUEUED','RUNNING','RETRYING','COMPLETED','FAILED','CANCELLED','DEAD_LETTERED')),
 scheduled_at TIMESTAMPTZ NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 started_at TIMESTAMPTZ, completed_at TIMESTAMPTZ, retry_count INT NOT NULL DEFAULT 0, max_retries INT NOT NULL CHECK(max_retries BETWEEN 0 AND 10),
 timeout_seconds INT NOT NULL CHECK(timeout_seconds BETWEEN 1 AND 300), result JSONB, error TEXT,
 idempotency_key VARCHAR(128), request_hash VARCHAR(64), version BIGINT NOT NULL DEFAULT 0, dispatch_token UUID, attempt_token UUID, worker_id UUID REFERENCES workers(id), lease_until TIMESTAMPTZ,
 UNIQUE(owner_id,idempotency_key)
);
CREATE INDEX task_ready_idx ON tasks(scheduled_at,priority DESC,created_at) WHERE status IN ('PENDING','SCHEDULED','RETRYING');
CREATE INDEX task_owner_idx ON tasks(owner_id,created_at DESC);
CREATE INDEX task_status_idx ON tasks(status,created_at DESC);
CREATE INDEX task_worker_idx ON tasks(worker_id) WHERE status='RUNNING';
CREATE INDEX task_lease_idx ON tasks(lease_until) WHERE status='RUNNING';
CREATE TABLE task_executions (
 id UUID PRIMARY KEY, task_id UUID NOT NULL REFERENCES tasks(id), worker_id UUID NOT NULL REFERENCES workers(id),
 started_at TIMESTAMPTZ NOT NULL DEFAULT now(), finished_at TIMESTAMPTZ, status TEXT NOT NULL, error TEXT, result JSONB
);
CREATE INDEX executions_task_idx ON task_executions(task_id,started_at DESC);
CREATE INDEX executions_finished_idx ON task_executions(finished_at) WHERE finished_at IS NOT NULL;
CREATE TABLE retry_history(id BIGSERIAL PRIMARY KEY,task_id UUID NOT NULL REFERENCES tasks(id),attempt INT NOT NULL, reason TEXT NOT NULL,next_at TIMESTAMPTZ NOT NULL,created_at TIMESTAMPTZ DEFAULT now());
CREATE TABLE recurring_task_definitions(id UUID PRIMARY KEY, owner_id UUID NOT NULL REFERENCES users(id),template JSONB NOT NULL, cron TEXT NOT NULL,next_at TIMESTAMPTZ NOT NULL,active BOOLEAN NOT NULL DEFAULT true);
CREATE INDEX recurrence_due_idx ON recurring_task_definitions(next_at) WHERE active=true;
CREATE TABLE outbox_events(id UUID PRIMARY KEY,seq BIGSERIAL UNIQUE NOT NULL,task_id UUID NOT NULL REFERENCES tasks(id),routing_key TEXT NOT NULL,payload TEXT NOT NULL,created_at TIMESTAMPTZ DEFAULT now(),published_at TIMESTAMPTZ,attempts INT NOT NULL DEFAULT 0);
CREATE INDEX outbox_pending_idx ON outbox_events(seq) WHERE published_at IS NULL;
CREATE TABLE audit_logs(id BIGSERIAL PRIMARY KEY,user_id UUID REFERENCES users(id),task_id UUID REFERENCES tasks(id),action TEXT NOT NULL,created_at TIMESTAMPTZ DEFAULT now());
CREATE TABLE task_artifacts(task_id UUID PRIMARY KEY REFERENCES tasks(id),filename TEXT NOT NULL,content_type TEXT NOT NULL,content BYTEA NOT NULL,created_at TIMESTAMPTZ DEFAULT now());
