# Database design

Flyway migration: backend/src/main/resources/db/migration/V1__initial.sql.

```mermaid
erDiagram
 USERS ||--o{ TASKS : owns
 USERS ||--o{ RECURRING_TASK_DEFINITIONS : defines
 USERS ||--o{ AUDIT_LOGS : acts
 TASKS ||--o{ TASK_EXECUTIONS : attempts
 WORKERS ||--o{ TASK_EXECUTIONS : executes
 WORKERS |o--o{ TASKS : claimed
 TASKS ||--o{ RETRY_HISTORY : retries
 TASKS ||--o{ OUTBOX_EVENTS : publishes
 TASKS ||--o| TASK_ARTIFACTS : creates
 TASKS ||--o{ AUDIT_LOGS : records
```

| Table | Purpose |
|---|---|
| users | UUID, unique email, bcrypt hash, role |
| tasks | owner, validated JSONB payload, status, scheduling policy, version, dispatch/attempt tokens, result |
| task_executions | attempt UUID, worker, timestamps, outcome, error and result |
| recurring_task_definitions | JSONB template, cron, next trigger |
| workers | capacity, heartbeat, completion/failure counts |
| retry_history | retry schedule, reason and count |
| audit_logs | admission, edit, cancellation and replay actions |
| outbox_events | unique event UUID + sequence; routing key, payload, confirmation status |
| task_artifacts | user-owned bounded CSV bytes and download metadata |

Indexes support owner listing, status filtering, due scheduling, running leases, execution history, recurrence and pending outbox. A unique (owner_id,idempotency_key) constraint allows multiple NULL keys and prevents duplicates for supplied keys. A request hash rejects key reuse with different content. Updates use prepared statement parameters and optimistic version checks before editing. Runtime state uses dispatch and attempt UUID fencing with conditional writes; retry/finalize locks task row in a transaction. Avoid N+1 retrieval by direct queries and aggregates.

For representative query plans, run from a local Compose stack:
```bash
docker compose exec postgres psql -U taskgrid -d taskgrid -c "EXPLAIN (ANALYZE, BUFFERS) SELECT id FROM tasks WHERE status IN ('PENDING','SCHEDULED','RETRYING') AND scheduled_at<=now() ORDER BY priority+floor(extract(epoch from(now()-scheduled_at))/60) DESC,scheduled_at,created_at,id LIMIT 1000"
```
A nearly empty database is not evidence of production query performance.
