# TaskGrid — Distributed Task Scheduling & Execution Engine

A Java 21 / Spring Boot and React portfolio project for asynchronous execution, scheduling, concurrency and failure handling.

**Implementation status:** source, infrastructure, UI, automated tests and documentation are implemented. Java application/test sources compile; frontend TypeScript, lint and production build pass. 22 JUnit tests passed, including six real PostgreSQL contracts. Full Docker/RabbitMQ/Redis/browser integration and worker scaling benchmarks have not been run in the authoring environment. See [verification](docs/verification.md) before claiming completion or using metrics on a resume.

## Why TaskGrid?

Applications often need to process reports, datasets and computation without blocking requests. TaskGrid admits work durably, dispatches tasks by priority, runs a bounded number of concurrent jobs, records attempts, retries failures and fences stale worker results. The React console is connected to the real REST API, not mock data.

### Implemented
- JWT registration/login, BCrypt, USER/ADMIN role and task ownership.
- Six allowlisted handlers: prime calculation, CSV summary, SHA-256 of UTF-8 content, CSV artifact generation, local SMTP and development failure simulation.
- Database-backed scheduling with a Java heap, FIFO tie-breaking, priority aging, future jobs and UTC cron recurrence.
- Durable RabbitMQ messaging with transactional outbox, confirmation-based publishing, dispatch tokens and at-least-once acknowledgement design.
- Independently scalable worker processes with bounded pools, prefetch and heartbeat/lease recovery.
- Retry backoff with jitter, dead-letter DB state and admin replay.
- React management console, real aggregate metrics, WebSocket invalidation plus polling.
- PostgreSQL indexed migrations, audit events, Redis admission rate limiting, Prometheus and Grafana.
- Docker Compose, GitHub Actions, tests, benchmark workload and optional AWS EC2 and Railway guidance.

## Architecture

```mermaid
flowchart TD
 A[React / Nginx] --> G[API Gateway]
 G --> R[(Redis rate limiting)]
 G --> S[Scheduler API & priority heap]
 G --> M[Monitoring API]
 A -->|WebSocket| M
 S --> DB[(PostgreSQL tasks + outbox)]
 S -->|Publisher confirms| Q[(RabbitMQ)]
 Q --> W1[Worker 1]
 Q --> W2[Worker 2]
 Q --> W3[Worker N]
 W1 --> DB
 W2 --> DB
 W3 --> DB
 S --> D[(Dead-letter queue)]
 M --> DB
 P[Prometheus] --> M
 F[Grafana] --> P
```

One Spring Boot artifact is deployed with four profiles (gateway, scheduler, worker, monitor) so roles are independently restartable and workers scale. The design intentionally uses shared PostgreSQL and JDBC rather than JPA because atomic SQL, advisory locks and attempt fencing are central to correctness. See [system design](docs/system-design.md), [database design](docs/database-design.md), [algorithms](docs/algorithms.md) and [failure recovery](docs/failure-recovery.md).

## Run it locally (Windows / macOS / Linux)

Requirements: Docker Engine with Compose v2 (Docker Desktop on Windows/macOS) and Python 3. A multi-container stack needs several GB of RAM and free disk space. Initial image builds can take several minutes while dependencies download.

1. Extract this repository into a folder and open the TaskGrid root in VS Code.
2. In a terminal from the project root:
   ```bash
   python scripts/init-env.py
   docker compose config --quiet
   docker compose up -d --build
   docker compose ps
   ```
   On Windows use `py scripts/init-env.py` if python is not on PATH.
3. Wait for the application containers to report healthy. Open **http://localhost:3000**.
4. Register a user or use the generated demo accounts (only development mode):
   - admin@taskgrid.local
   - user@taskgrid.local
   - password: DEMO_PASSWORD in your own generated .env file.
5. Select **New task**, choose Prime computation, limit 20, click Submit. A completed result should show 8 primes and largest prime 19.
6. Create a **FAIL** task with 2 retries to explore retry and dead-letter behavior. Use admin role to replay a dead-lettered task.
7. Scale workers:
   ```bash
   docker compose up -d --scale worker-service=3
   ```

Local consoles: application 3000, Mailpit 8025, Prometheus 9090, Grafana 3001 (admin + GRAFANA_PASSWORD from .env). The database, RabbitMQ and Redis do not publish host ports. Swagger scheduler API: http://localhost:3000/swagger-ui/index.html.

### Test the deployment
```bash
python scripts/smoke.py
docker compose logs --tail=100 scheduler-service worker-service
```
Smoke test validates real HTTP login/registration, task completion, ownership, invalid input, idempotency and cancellation. Frontend E2E: install Playwright browser and run from frontend: `npm ci && npx playwright install chromium && npm run test:e2e`. This requires the working Compose deployment.

Standalone tests: `mvn -f backend/pom.xml verify` with Java 21, Maven and Docker for Testcontainers. JaCoCo report at backend/target/site/jacoco/index.html. Frontend: `cd frontend && npm ci && npm run lint && npm run build`. The optional LocalPostgresContractTest accepts an isolated, pre-migrated real database through TASKGRID_TEST_DB_URL, TASKGRID_TEST_DB_USER and TASKGRID_TEST_DB_PASSWORD.

### Cloud hosting (optional)

See [Railway deployment](infrastructure/railway/README.md) or [AWS EC2 deployment](docs/aws-deployment.md). Neither is a verified live deployment.

## Environment variables

| Variable | Meaning |
|---|---|
| POSTGRES_PASSWORD, RABBIT_PASSWORD, REDIS_PASSWORD | Random private infrastructure credentials |
| JWT_SECRET | Generated HMAC key, at least 32 bytes |
| TASKGRID_DEVELOPMENT | true enables seed/demo/failure handler |
| DEMO_PASSWORD | Seed password (not committed) |
| WORKER_CONCURRENCY | Consumer + executor concurrency (default 4) |
| WEB_ORIGIN | WebSocket origin, default http://localhost:3000 |
| WEB_BIND, WEB_PORT | Frontend host binding, loopback by default |
| GRAFANA_PASSWORD | Grafana local admin password |

Never commit .env. Running init-env.py preserves an existing file. Changing credentials after volumes are initialized requires a deliberate migration, not merely editing .env.

## Code layout
```
taskgrid/
  backend/       Spring Boot, four process profiles, migrations and tests
  services/      Deployment role descriptions
  frontend/      React TypeScript console, Vite, TanStack Query, Recharts
  infrastructure/ Prometheus, Grafana, AWS and Railway configuration
  scripts/       Local secret setup and real HTTP smoke test
  benchmarks/    k6 workload, heap benchmark, measured results and coverage
  docs/          Architecture, algorithms, API, recovery, interview guide
  .github/       CI workflow
  docker-compose.yml
```

## Performance and test evidence

[Real test and benchmark results](benchmarks/results/README.md) include 22 passing tests, JaCoCo coverage (47.0% of application lines in the tested selection), and measured single-process heap benchmark. For example, 100,000 synthetic heap candidates built in median 12.554 ms and drained in median 105.564 ms in this environment. These are algorithm timings, **not distributed cluster throughput**.

![Measured heap benchmark](benchmarks/results/heap-local.png)

## Troubleshooting
- Docker missing/not running: start Docker Desktop or install Docker Compose. The project cannot run its full stack without PostgreSQL, RabbitMQ and Redis.
- Port in use: change WEB_PORT in .env and WEB_ORIGIN to the matching browser URL; regenerate frontend container with `docker compose up -d`.
- Unhealthy: inspect `docker compose ps`, `docker compose logs scheduler-service`, `docker compose logs api-gateway`. Validate .env and ensure Docker memory is adequate.
- First run fails pulling a dependency: retry on a network with Maven Central and npm access.
- No tasks complete: check registered workers, RabbitMQ health and scheduler outbox logs. Don't delete durable volumes as a troubleshooting shortcut.
- Stop while preserving data: `docker compose down`. Delete everything only if intended: `docker compose down -v`.

## Engineering trade-offs and limitations
This is production-inspired, not production-hardened. It is not an Amazon-scale benchmark or a managed service. SQL-based scheduler locking replaces Redis locks; Spring JDBC replaces JPA/Hibernate; services share a database and artifact. File checksums operate on UTF-8 text (not arbitrary binary). SMTP is local-only and external email effects are not exactly once. Cron skips missed ticks; recurrence disable does not cancel existing jobs. Broker dead-letter notifications are retained for audit; the DB row is authoritative. Dashboard uses status and timestamp aggregates; richer queue/worker historical metrics, tenant quotas, stronger service isolation and broker high availability would be future work. No AWS resources were provisioned. See [verification checklist](docs/verification.md).

## Documentation
[System design](docs/system-design.md) · [Algorithms](docs/algorithms.md) · [API](docs/api-reference.md) · [Database](docs/database-design.md) · [Failure recovery](docs/failure-recovery.md) · [Performance](docs/performance.md) · [Optional AWS](docs/aws-deployment.md) · [36 interview questions](docs/interview-guide.md)

## Suggested resume bullets (verify your own implementation and understanding)
- Implemented a distributed task engine with a priority heap, FIFO scheduling and aging, backed by durable PostgreSQL task state.
- Designed transactional outbox publishing and token-fenced task claims to handle duplicate deliveries and interrupted execution.
- Developed six allowlisted task handlers and concurrent worker processes with bounded execution, backoff, retries and dead-letter recovery.
- Validated scheduling, handlers and persistence with 22 passing automated tests, including six real PostgreSQL contracts for idempotency, state fencing and rollback.

License: MIT.
