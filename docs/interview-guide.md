# Project-specific interview guide

## Two-minute explanation
TaskGrid solves asynchronous workload execution: submitting a CPU or I/O job should not block a request thread, and restarting a worker should not lose the job. I designed a Java/Spring system where PostgreSQL stores a task, the scheduler uses a priority heap and aging, and a transactional outbox publishes messages to RabbitMQ. Workers have bounded executors and independent identities. Claims and results are guarded by unique dispatch and attempt tokens so duplicate messages or stale workers cannot corrupt durable task state. Failed jobs use exponential backoff with jitter, then dead-letter state. A Redis rate limiter protects the gateway, and a React dashboard reads real task metrics. The project uses one shared schema and one Spring image with four deployable roles rather than complex independently built microservices; this is a deliberate portfolio trade-off. Tests verify scheduler policy, handlers and real database contracts. Docker is required to verify full broker integration; no cluster throughput claims are made without the corresponding experiment.

## Questions and answers
1. **Why asynchronous jobs?** A REST admission request can commit quickly while workers process independently, avoiding long request lifetimes and decoupling workload spikes.
2. **Why RabbitMQ instead of Redis lists?** Confirmed persistent publishing, routable durable queues, acknowledgement/redelivery and prefetch are explicit primitives. Redis is better used for short-lived gateway counters here.
3. **Why PostgreSQL?** ACID transactions hold task and outbox consistency, unique constraints enforce idempotency, JSONB stores varied inputs, and SQL guards enforce transitions.
4. **Why Java?** Strong typing, thread pools, mature transaction support and a robust ecosystem. The important DSA and concurrency choices are visible directly.
5. **What chooses the next job?** A heap compares effective priority, then eligibility timestamp, creation timestamp and ID.
6. **Why not keep tasks only in the heap?** Process failure loses memory. PostgreSQL is authoritative and reconstructs the heap each dispatch.
7. **What is heap insertion complexity?** O(log n), removal O(log n), peek O(1), storage O(n).
8. **Why rebuild periodically?** Priorities change with elapsed waiting time; mutating comparison keys in an existing heap violates heap ordering.
9. **How does aging help?** It increases priority each minute of eligible waiting, eventually overtaking newer higher-base-priority tasks under finite load.
10. **Is strict priority across workers guaranteed?** No. Already published tasks are not preempted, and durations/concurrency reorder completions.
11. **What if two schedulers dispatch together?** A PostgreSQL transaction advisory lock serializes dispatcher transactions; row locks and conditional changes prevent duplicate state transitions.
12. **Why a monotonic outbox sequence?** now() is fixed within a PostgreSQL transaction, so timestamps can tie; sequence records preserve order.
13. **What is transactional outbox?** A task state change and durable event insert share one database commit, preventing the database-success/broker-failure dual-write gap.
14. **What if publish succeeds but confirm processing crashes?** Event may be republished. Matching dispatch token and QUEUED state allow only one claim.
15. **Do you guarantee exactly-once?** No. Broker delivery is at least once; fenced DB mutations are idempotent, external effects need their own deduplication.
16. **How is submission idempotent?** Unique (owner,key) and a digest of the request reject conflicting reuse and return the same task on a repeated request.
17. **How are claims atomic?** UPDATE with status QUEUED and dispatch token in WHERE; returning row denotes success, followed by execution record in same transaction.
18. **How are stale worker results rejected?** The attempt token changes on claim and completion checks RUNNING + matching attempt in the same SQL update.
19. **What happens when a worker dies?** Missing heartbeats or expired lease trigger fenced failure, retry scheduling or terminal dead-letter.
20. **How does cancellation work?** State updates immediately; worker polls ownership and interrupts bounded handler computation. Existing external effects cannot be undone.
21. **What is backpressure here?** Fixed consumer concurrency, prefetch=1, bounded local executor and queue depth cap.
22. **Why an executor and concurrent map?** Limit concurrent work and track futures by attempt without unsafe shared collections.
23. **How is retry delay calculated?** Exponential base starting at one second, cap 256s, up to 50% jitter to desynchronize retries.
24. **How is a permanent failure handled?** Invalid payload discovered during execution becomes FAILED; retryable errors run through retry budget and DEAD_LETTERED.
25. **Which indexes matter?** Partial ready and lease indexes, owner/creation index, outbox pending sequence index, execution/task index.
26. **Why JDBC not an ORM?** Explicit SQL makes conditional updates, lock acquisition, JSONB and sequence ordering auditable without implicit flush behavior.
27. **How is RBAC enforced?** JWT signed by server and checked at gateway and services, admin routes protected by role, task rows filtered by owner except administrators.
28. **What is the Redis algorithm?** One Lua script increments a per-identity counter and sets expiry on the first increment atomically, avoiding a lost-expiry race.
29. **How do input limits matter?** Bounded JSON and handler-specific limits prevent arbitrary shell/network operations and uncontrolled memory/CPU use.
30. **How do you measure p95?** PostgreSQL percentile_cont over completed attempt duration; API HTTP request duration is a separate Prometheus metric.
31. **How are live updates implemented?** Monitoring WebSocket validates JWT then sends scoped invalidation when task version aggregate changes. TanStack Query refreshes real API results; polling remains a fallback.
32. **How would you scale to 100x?** Workload partitions, horizontally scaled worker pools, broker replication, separate DB roles/storage, archived history and indexed priority buckets; optimize based on real profiling.
33. **What are the CAP trade-offs?** On loss of DB connectivity, cannot safely commit a state transition; processing availability degrades to preserve consistency. The project is not a distributed consensus implementation.
34. **What is the deployment trade-off?** Single EC2 Compose is easy to demo but single point of failure. Production uses redundant components and infrastructure secrets/monitoring.
35. **What challenges were observed?** Maven direct DNS failed in the authoring sandbox; Java sources were checked with the compiler API and pinned compile jars, and core DB tests used an isolated native PostgreSQL. The first outbox ordering design depended on timestamps; durable sequence ordering now avoids transaction-timestamp ties. These are actual implementation/verification issues, not invented production incidents.
36. **What is not verified?** Full container boot, RabbitMQ publisher/consumer delivery, Redis Lua in the live service, websocket browser flow, Testcontainers and load benchmarks require Docker/CI validation.
