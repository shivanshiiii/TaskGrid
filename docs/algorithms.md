# Algorithm notes

## Durable priority queue

The dispatcher runs every 500 ms. A PostgreSQL transaction-scoped advisory lock serializes dispatchers; the database queries up to 1,000 due candidates in effective priority order and locks selected rows, skipping rows held by other operations. Rebuilding makes dynamic priority aging correct: heap keys are computed using one fixed instant.

```text
if not acquire_database_transaction_lock(): return
slots = min(32, max(0, 256 - queued_count))
ready = select eligible tasks ordered by
        base_priority + floor(wait_seconds / 60) descending,
        eligible_at ascending, created_at ascending, id
heap = empty binary heap
for each candidate: insert(candidate)
while slots > 0 and heap not empty:
    task = pop_max(heap)
    atomically set QUEUED with new dispatch token
    insert outbox event with monotonic sequence
commit transaction
```

Base priorities 1–10; effective priority adds one point per full eligible minute waited. Scheduled tasks are not eligible early. FIFO on equal effective priority uses eligible time then creation time then ID (deterministic tie-break). Heap inserts and pops are O(log n), peek O(1); rebuilding using repeated inserts costs O(n log n), storage O(n). Java PriorityQueue is not thread-safe in isolation, but this heap is transaction-local and never shared across threads; DB synchronization serializes competing scheduler processes. A database scan/sort also has a cost (depends on eligible cardinality and indexes); the 1,000-row bound controls application memory, not necessarily DB sorting work. O(n) heapify is an improvement if the comparator and collection construction are redesigned.

## Worker
- Hash map registry: constant-average lookup by allowlisted task type.
- ConcurrentHashMap: tracks futures for active attempts.
- ThreadPoolExecutor + bounded ArrayBlockingQueue: limits handler threads and pending local futures.
- Rabbit listener concurrency + prefetch=1 applies messaging backpressure.
- Prime handler uses the sieve of Eratosthenes: O(n log log n) time, O(n) memory, bounded at 5 million. Interrupt checks implement cooperative cancellation.
- SHA-256 streaming is not used: UTF-8 content is bounded to 120k characters, O(n) work.
- CSV parser visits each row; summary accumulator uses constant space aside from parser, input and output.

## Retries and state transitions
Exponential base 2^retryCount (capped at 256 seconds), with uniform integer jitter up to half the base; delay 1–384 seconds. Permanent invalid handler data fails without retry. Transient errors and timeouts use the retry budget; after exhaustion, durable DEAD_LETTERED state plus a notification outbox event.

```mermaid
stateDiagram-v2
 [*] --> PENDING
 [*] --> SCHEDULED
 PENDING --> QUEUED
 SCHEDULED --> QUEUED
 RETRYING --> QUEUED
 QUEUED --> RUNNING
 RUNNING --> COMPLETED
 RUNNING --> RETRYING
 RUNNING --> FAILED
 RUNNING --> DEAD_LETTERED
 PENDING --> CANCELLED
 SCHEDULED --> CANCELLED
 QUEUED --> CANCELLED
 RUNNING --> CANCELLED
 RETRYING --> CANCELLED
 FAILED --> PENDING: retry
 DEAD_LETTERED --> PENDING: admin replay
```

Task edit can move between pending/scheduled before dispatch. Conditional updates, row locks and execution tokens enforce transitions. The state machine is explicit in Policy and SQL guards. A higher-priority late arrival cannot overtake messages already published; priority ordering is dispatch-level, not strict global preemption.
