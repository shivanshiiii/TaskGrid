# Failure recovery

```mermaid
flowchart TD
 A[Worker claims using dispatch token] --> B[Running attempt with unique token]
 B --> C{Result before lease expiration?}
 C -->|Success| D[Fenced result commit and ACK]
 C -->|Permanent failure| E[FAILED and ACK]
 C -->|Transient failure or lost heartbeat| F{Retries left?}
 F -->|Yes| G[RETRYING, jittered next time]
 G --> H[Scheduler creates fresh dispatch token and outbox]
 H --> A
 F -->|No| I[DEAD_LETTERED and outbox event]
 I --> J[Admin replay resets retry budget]
 J --> H
```

- Scheduler crash before commit: both QUEUED and outbox insert roll back. After commit but before publish, the pending outbox row is retried.
- Broker confirm received but DB commit lost: outbox may be published again. Only the matching dispatch token can claim a QUEUED task; duplicates are acknowledged without execution.
- Worker dies while executing: after heartbeat exceeds 15 seconds or execution lease expires, scheduler calls the fenced failure method, returning a retryable task to the delayed queue or dead-lettering it.
- Stale worker finishes after recovery: status/attempt token conditional update affects zero rows. Old queued messages cannot claim a new dispatch token.
- Cancel marks status immediately and finishes the current attempt as CANCELLED. Worker checks ownership every 250 ms and requests interrupt; already emitted side effects cannot be undone. Cancellation is cooperative; bounded handlers reduce runaway risk.
- Worker ACK follows durable result/failure writes. Lost acknowledgement is safe for task state because redispatched work has a different dispatch token. Delivery is at least once, not exactly once.
- RabbitMQ dead queue retains notifications (and invalid messages). DB DEAD_LETTERED rows are authoritative for inspection/replay; replay creates a new work event, not removal of the historic broker event. Production needs archival/purge policy.
- Cron triggers are UTC; after downtime the next trigger advances from current time instead of backfilling all missed ticks.
- Database is single-node and shared; no consensus replication or disaster failover is implemented.

## Failure drills (local Compose)
1. Run python3 scripts/smoke.py.
2. Submit a FAIL task with retries 2 and watch attempts. Admin can replay the dead-lettered task in UI.
3. Schedule a computational task while worker-service is stopped, bring the worker up, and verify execution resumes. To exercise active worker death with fast tasks, build a bounded larger workload or reduce concurrency; confirm RUNNING first, then run docker compose kill worker-service. Restart and examine execution history and stale lease recovery.
4. Stop scheduler after tasks are admitted, restart, observe pending work recover.
5. Use the LocalPostgresContractTest and PersistenceTest for duplicate claims, transactional rollback and stale result fencing. Actual broker redelivery/failure drills require Docker and are not yet measured.
