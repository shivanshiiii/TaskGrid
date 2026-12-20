# REST API

Prefix: /api/v1, through the frontend reverse proxy at http://localhost:3000/api/v1. JSON except report downloads. Protected requests use Authorization: Bearer <JWT>. JWT lifespan: two hours. Registration always creates USER. Demo admin account is seeded only when development mode and DEMO_PASSWORD are enabled. Standard HTTP statuses include 201, 200, 204, 400, 401, 403, 404, 409, 413, 429, 502 and 503.

| Method | Path | Description |
|---|---|---|
| POST | /auth/register, /auth/login | email and password, token + role returned |
| POST | /tasks | create validated task (Idempotency-Key optional) |
| GET | /tasks | search, type, status, priority, sort, page, size |
| GET | /tasks/{id} | owner/admin details |
| PATCH | /tasks/{id} | name, priority, scheduledAt, version; pending/scheduled only |
| POST | /tasks/{id}/cancel | stop eligible work |
| POST | /tasks/{id}/retry | failed task or admin dead-letter replay |
| GET | /tasks/{id}/executions | latest 100 attempts |
| GET | /tasks/{id}/result | JSON result, 404 if absent |
| GET | /tasks/{id}/artifact | authenticated CSV download |
| GET | /recurrences | schedules |
| DELETE | /recurrences/{id} | disable recurrence |
| GET | /workers, /workers/{id} | admin only |
| GET | /metrics/overview | counts, success rate and execution latency |
| GET | /metrics/throughput, /metrics/latency | last 30 minutes |
| GET | /admin/dead-letter | admin DB dead-letter inspection |
| POST | /admin/dead-letter/{id}/replay | admin manual replay |

Swagger UI: http://localhost:3000/swagger-ui/index.html. Authorize with a login JWT. Scheduler OpenAPI lists scheduler endpoints; monitoring endpoints described here. Auth uses same-origin requests through Nginx, not cross-origin browser APIs.

```json
{
  "name": "Count primes",
  "description": "Prime benchmark",
  "type": "PRIMES",
  "payload": {"limit": 100000},
  "priority": 7,
  "timeoutSeconds": 30,
  "maxRetries": 2,
  "scheduledAt": null,
  "cron": null
}
```

Payload per type:
- PRIMES: limit (integer 2–5,000,000).
- CSV: csv text and column name.
- CHECKSUM: content (UTF-8 text).
- REPORT: csv text; output is formula-escaped CSV.
- EMAIL: to (must end .test), subject, body. Local SMTP only.
- FAIL: empty object, development profile only.

Task priorities 1–10. Timeout 1–300s, maximum retries 0–10. Cron is six-field Spring syntax, UTC, optional. Body limit 256 KiB. Text file content limit 120,000 characters. API data uses snake_case for persisted task fields and camelCase for submission DTOs.
