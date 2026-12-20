# Railway deployment (no Docker Desktop required)

This is the original TaskGrid stack. Railway builds the containers remotely from the backend and frontend Dockerfiles.

## Deployment status

Hosted deployment has not been completed. The free plan resource provision limit prevented setup; no public domain or hosted smoke test is available.

## Target services

| Service | Source | Private port |
| --- | --- | --- |
| postgres | PostgreSQL 16 / official Railway Postgres template | 5432 |
| redis | Redis template | 6379 |
| rabbitmq | rabbitmq:4.0.7-management-alpine, persistent /var/lib/rabbitmq | 5672 |
| mailpit | axllent/mailpit:v1.22.3 (internal SMTP only, optional) | 1025 |
| scheduler-service | backend/Dockerfile | 8080 |
| worker-service | backend/Dockerfile | 8080 |
| monitoring-service | backend/Dockerfile | 8080 |
| api-gateway | backend/Dockerfile | 8080 |
| frontend | frontend/Dockerfile.railway | 80 |

Keep database, Redis, RabbitMQ, SMTP and backend services private. Publish only frontend over HTTPS. Start one worker instance initially; add replicas only when the plan budget permits. Prometheus/Grafana remain optional local monitoring components to minimize hosted resource usage.

Use unique generated credentials and Railway variable references (never commit secrets). Configure PostgreSQL and Redis templates before referencing their variables; use their actual variable names. The backend JDBC URL must be jdbc:postgresql://<private-db-host>:5432/<db-name>, not the postgres URI from a template. Set POSTGRES_USER, POSTGRES_PASSWORD, RABBIT_HOST, RABBIT_USER, RABBIT_PASSWORD, REDIS_HOST, REDIS_PASSWORD, JWT_SECRET, SMTP_HOST (if mailpit enabled), WEB_ORIGIN=https://<frontend-domain>, TASKGRID_DEVELOPMENT=false, WORKER_CONCURRENCY=2, and SERVER_PORT=8080 as applicable. Set SPRING_PROFILES_ACTIVE to scheduler, worker, monitor and gateway respectively; no database credentials needed for gateway. Set SCHEDULER_URL=http://scheduler-service.railway.internal:8080 and MONITORING_URL=http://monitoring-service.railway.internal:8080 on gateway.

Deploy backend roles in order, scheduler first after dependencies are healthy, then worker, monitoring, gateway. Configure healthcheck /actuator/health/readiness. Generate frontend domain targeting port 80 and configure monitor WEB_ORIGIN before deploying the frontend. Railway private DNS service names must match the names in nginx.railway.conf. Validate the domain, registration/login, task completion, retry/cancellation, ownership, real metrics, and live WebSocket updates before treating the deployment as complete.

Source uploads can use Railway CLI `railway up ./backend --path-as-root --project <project-id> --environment <environment-id> --service <service-id> --detach`, repeated for each role. For frontend, set its Dockerfile path to Dockerfile.railway prior to deployment and upload ./frontend. Use explicit project/service IDs. Authentication is required to upload local files. No GitHub repository is needed for CLI uploads.

The free allowance is shared with other resources; do not upgrade or remove unrelated services without explicit approval. Actual deployment and hosted smoke tests remain pending.
