# System design

TaskGrid is a local-first, asynchronous job execution system. It prioritizes correctness and inspectable failure modes over a superficially large number of microservices.

```mermaid
flowchart LR
 UI[React console] --> N[Nginx]
 N --> G[API gateway]
 G --> S[Scheduler + auth API]
 G --> M[Monitoring API]
 N -->|WebSocket| M
 G --> R[(Redis rate limiter)]
 S --> P[(PostgreSQL)]
 S -->|confirmed outbox publish| Q[(RabbitMQ work queue)]
 Q --> W1[Worker process]
 Q --> W2[Worker process]
 W1 --> P
 W2 --> P
 W1 --> SMTP[Local Mailpit]
 S --> D[(RabbitMQ dead-letter queue)]
 M --> P
 PR[Prometheus] --> G
 PR --> S
 PR --> W1
 PR --> W2
 PR --> M
 GR[Grafana] --> PR
```

One Maven module produces one Spring Boot image, started four times with mutually exclusive roles. This removes repetitive build and DTO maintenance but is not independent source-level microservices. A role can be scaled or restarted independently. The gateway has no database access; it authenticates JWTs, applies Redis limits, bounds request size and proxies requests. Scheduler owns users, task admission, recurrence, dispatch and outbox. Workers atomically claim and finish tasks using the shared state contract; monitoring reads it. Shared PostgreSQL with common credentials is a portfolio trade-off: production would assign separate least-privilege database roles or separate stores and use authenticated event/result APIs.

Java 21 provides explicit concurrency, typing, mature Spring tooling. PostgreSQL provides ACID transactions, unique constraints, indexed queries, advisory transaction locks and row-level locking. Explicit JDBC is intentionally used instead of JPA/Hibernate because the important correctness primitives are conditional SQL updates, row locks, JSONB and outbox transactions. Redis is used for atomic expiring admission counters, not as a correctness-critical scheduler lock. PostgreSQL advisory transaction locks avoid Redis lease/fencing hazards. RabbitMQ provides durable routing, persisted messages, publisher confirms, prefetch and manual acknowledgement. The exchange is not the sole durable truth.

```mermaid
sequenceDiagram
 actor U as User
 participant G as Gateway
 participant S as Scheduler
 participant DB as PostgreSQL
 participant Q as RabbitMQ
 participant W as Worker
 U->>G: POST task + idempotency key
 G->>S: Validated JWT request
 S->>DB: Insert unique owner/key + audit
 S-->>U: 201 task ID
 S->>DB: Lock, heap order, QUEUED + outbox
 S->>Q: Publish durable message
 Q-->>S: Broker confirm
 S->>DB: Mark outbox published
 Q->>W: Deliver task ID + dispatch token
 W->>DB: Conditional claim + execution row
 W->>W: Bounded computation
 W->>DB: Fenced result transaction
 W->>Q: ACK
```

Service consistency: a task is admitted synchronously to PostgreSQL; dispatch, execution and monitoring are eventually consistent. A network partition to the database prevents safe state writes; availability is sacrificed rather than accepting conflicting completion results. A broker partition leaves pending outbox records. Redis outage fails gateway admission closed. Monitoring can degrade without stopping the processing pipeline. No exactly-once guarantee: DB state is fenced, external SMTP side effects are not.

Scaling: add worker processes if CPU-heavy workloads and available cores warrant it; independently tune worker concurrency. Broker prefetch=1 per consumer and 256 outstanding QUEUED cap bound buffering; high priority is guaranteed among eligible undispatched candidates in the scheduler, not already-published tasks or completion order. At 10x/100x, partition queues by work class/tenant, limit per-tenant quotas, isolate DB ownership, add archive partitions and broker replication, replace full dynamic priority sorting with indexed buckets, and horizontally scale gateway with trusted ingress rate keys. Measure first.
