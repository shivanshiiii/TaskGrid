# Performance experiments

See benchmarks/results for actual measurements. The in-process heap benchmark measures Java algorithm time, not real distributed throughput. No API or cluster performance numbers have been claimed from a system that has not been launched end to end.

## Target deployment benchmark protocol
1. Run Docker Compose and authenticate through the dashboard, using a temporary test account. Export the JWT as TOKEN for k6 without committing it.
2. For each worker count 1, 2, 4, run:
   ```bash
   docker compose up -d --scale worker-service=1
   k6 run --summary-export=benchmarks/results/one-worker.json benchmarks/load.js
   ```
   Change worker count and output name. Use identical workload, think time, CPU limits and duration.
3. Collect per-minute completed task counts, queue waiting time, execution time, p50/p95/p99 API latency, error rate, and worker utilization; separate completed jobs per second from API requests per second.
4. Before each trial, wait until prior tasks finish. Repeat three times; report median and spread. If the rate limiter throttles, reduce VUs or use separate authenticated accounts. A single tenant has a 600 API request/min default limit, including the status-read requests.
5. Record host CPU, memory, Docker versions, Java version, task mix, worker concurrency and duration. Increasing workers on the same CPU may not improve CPU-bound throughput.

k6 script supports mixed submissions/reads, VUS, DURATION, THINK_TIME and PRIME_LIMIT. A proper failure-recovery experiment records time from confirmed worker kill to fresh claim and terminal completion, not just heartbeat timeout. Grafana shows task counts and HTTP percentile histograms, not invented benchmark values.

## Repeat the in-process heap benchmark
After compiling the backend with Maven, run from the repository root:
```bash
javac -cp backend/target/classes -d benchmarks benchmarks/HeapBenchmark.java
java -cp "backend/target/classes:benchmarks" HeapBenchmark
```
Use a semicolon instead of colon in the Java classpath on Windows. Benchmark values vary with JVM warmup, CPU and system load.
