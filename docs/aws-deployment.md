# Optional AWS EC2 deployment

No AWS resources have been provisioned. This is an optional deployment plan, not a verified deployed environment. Resources may incur charges; check current regional pricing and set a budget before launching. A local deployment is sufficient for project demonstration.

## Setup

1. Create a suitably sized Linux EC2 instance (start with at least 4 GB RAM for this multi-container stack; more may be needed for Gradle/Maven/npm builds, Grafana and multiple workers). Choose Ubuntu and a persistent encrypted EBS volume. Use a non-root user and key/SSM-based access.
2. Keep inbound SSH restricted to your IP or use Systems Manager. Open 443 and optionally 80 for certificate renewal/redirect only. Never expose PostgreSQL, Redis, RabbitMQ management, Mailpit, Prometheus or Grafana directly to the Internet. Bind application port on loopback.
3. Install Docker Engine and Compose plugin following the official setup for the instance OS. Clone your own GitHub repository on the instance; never put secrets into Git.
4. Run python3 scripts/init-env.py. Set TASKGRID_DEVELOPMENT=false, clear DEMO_PASSWORD and set WEB_ORIGIN=https://your-domain.example; WEB_BIND stays 127.0.0.1. Use a new persistent database volume so development users are not carried over. Use ordinary registration. To grant admin, perform an explicitly authorized, auditable database role update for your own account and re-login.
5. Run docker compose up -d --build --wait. Verify docker compose ps, docker compose logs, curl http://127.0.0.1:3000 and the actual application.
6. Configure HTTPS with a reverse proxy (example Caddy config in infrastructure/aws/Caddyfile). Point a DNS name that you own to the instance and install Caddy according to its official Linux instructions. Replace the placeholder hostname. Keep the Compose web port private. If there is another reverse proxy, adapt trusted client IP handling; the gateway currently sees Nginx's supplied client address, which is the proxy address behind Caddy, making login limits shared.
7. Restrict access to Mailpit/Grafana, use SSH forwarding when required, e.g. ssh -L 3001:localhost:3001 user@host. For logs, use a dedicated least-privilege EC2 instance role and CloudWatch Agent if desired. Keep IAM permissions scoped to the actual log groups; do not embed AWS keys. Setup/retention and CloudWatch billing need independent verification.
8. Back up database and volume snapshots:
   ```bash
   docker compose exec -T postgres pg_dump -U taskgrid -d taskgrid -Fc > taskgrid-backup.dump
   ```
   Restore to a fresh isolated database before replacing production data. Database and RabbitMQ queue contents are not one atomic backup; after a restore, reconcile QUEUED/outbox rows and incomplete attempts. Keep encrypted backups outside the instance.
9. Back up, terminate test EC2 instances when finished, and delete unused volumes, snapshots, public IPs, DNS zones and log groups when no longer needed. Confirm this will not delete your intended data. Never assume free-tier eligibility.

Advanced option: ECR for immutable image releases, RDS PostgreSQL for managed durable storage, ElastiCache for Redis-compatible admission rate limiting, and a managed message broker or replicated RabbitMQ. Private subnets, IAM policies, secrets manager, TLS and network design require deliberate setup and may materially increase cost. No Terraform apply, ECR push or CloudWatch setup has been performed.
