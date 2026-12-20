# Implementation and verification checklist

Date: 19 December 2026. This is an honest implementation checkpoint, not a claim of completed production deployment.

| Work item | Status |
|---|---|
| Repository, PostgreSQL schema and Dockerfiles | Implemented; schema executed on native PostgreSQL 16.8 |
| Authentication, resource ownership and JWT configuration | Sources compiled; direct ownership/admission contract passed; HTTP auth end-to-end pending |
| Task handlers | Unit tests passed (SMTP actual delivery and dev failure through broker pending) |
| Durable heap priority dispatch | Unit tests and real DB order/eligibility contract passed |
| Transactional outbox, duplicate claim, retry exhaustion and stale fencing | Real DB contracts passed; actual broker publish/confirm and redelivery pending |
| Worker concurrency, heartbeat, leases, timeouts | Implemented and compiled; DB recovery contract passed; live stopped-worker drill pending |
| Monitoring REST / dashboard | Query contract and frontend build/lint passed; live UI/API integration pending |
| React responsive UI | Source and production bundle build pass; actual browser rendering/screenshot pending (Chromium binary unavailable) |
| Maven unit/integration suite | Test sources compiled; 22 selected tests executed using Java compiler/JUnit console; full Maven dependency resolution incomplete due slow proxy |
| Docker Compose validation/boot | YAML parsed and references reviewed; Docker binary absent, actual docker compose config and run pending |
| Testcontainers, Playwright, CI | Implemented tests/workflow; not executed locally |
| JaCoCo | Real report for selected tests: 47.0% application line coverage; full suite pending |
| Benchmarks | Real heap microbenchmark run; k6 and horizontal scaling not run |
| AWS | Optional documentation and Caddy template only; no provisioning |

## Reproduce the next validation steps
1. Install Docker Desktop/Compose, then follow README setup.
2. Run docker compose config --quiet, docker compose up -d --build, docker compose ps.
3. Run python scripts/smoke.py; run Playwright E2E against localhost:3000.
4. Run mvn -f backend/pom.xml verify in Java 21 environment. CI also runs frontend lint/build/audit and Compose smoke.
5. Run documented failure drills and 1/2/4 worker k6 experiments. Save measured results. Do not claim benchmark values until reproduced in your own environment.

## Design deviations
- One build artifact and four deployable process profiles instead of four separate Maven projects.
- Spring JDBC and transactional SQL, no JPA entities/Hibernate.
- PostgreSQL advisory locks instead of Redis lock tokens; Redis used for atomic rate limiting.
- Broker dead-letter notification plus DB admin replay; broker message browsing/cleanup UI not included.
- UTF-8 file content input, not binary multipart uploads.
- User settings display account and sign-out; password reset/email verification/refresh tokens not implemented.
- Dashboard is implemented but no live screenshot was captured because Chromium executable was missing. No fabricated screenshot or metric chart is supplied.
- Prometheus polls current DB task counters/gauges; richer per-handler histograms and historical queue/utilization metrics are a next step.
- No infrastructure service is publicly exposed by default; optional AWS has not been executed or cost-estimated.

Frontend dependency audit: after upgrading Vite, React Router, ESLint tooling, PostCSS and Playwright to fixed compatible versions, npm audit reported zero known vulnerabilities at the time of the scan. TypeScript, lint and production build were rerun successfully. This scan covers npm dependencies only, not Java/container vulnerabilities.
