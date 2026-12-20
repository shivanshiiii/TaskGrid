# Measured results (19 December 2026)

## Java checks
- Java 21.0.13.1 source compilation: all application and test classes compiled using the Java compiler module and pinned dependency JARs.
- 22 tests passed: 16 JUnit scheduling/handler tests and 6 database contracts against isolated native PostgreSQL 16.8. See junit-output.txt.
- JaCoCo 0.8.12 reported 140/298 lines (47.0%), 1,887/4,361 instructions (43.3%), and 117/322 branches (36.3%) for the application. Results are from the 22-test selection, not the full Maven/Compose suite. The lack of end-to-end service coverage is a known gap. Read coverage.csv or coverage.xml. Run Maven verify to generate the full browsable JaCoCo HTML report.

## Heap microbenchmark
Synthetic candidate priorities and wait durations from a seeded random generator, all eligible, three JVM warmups, five measured iterations per size. Java 21.0.13.1; host AMD EPYC 9V74 CPU, 9 visible logical CPUs, approximately 10 GB visible memory; an isolated authoring container with possible scheduling noise. Single-threaded in-process scheduling only.

| Candidates | Median heap construction (ms) | Median full drain (ms) |
|---:|---:|---:|
| 1,000 | 0.332 | 0.981 |
| 10,000 | 1.734 | 8.795 |
| 100,000 | 12.554 | 105.564 |

Raw iterations: heap-local.csv. Chart: heap-local.png.

These are measured algorithm times, NOT task throughput, request latencies or distributed worker scaling. No Docker-based throughput comparison, SMTP delivery, broker integration or k6 run was conducted here. Re-run the full workload on your host using docs/performance.md before claiming cluster-level metrics.

Frontend dependency audit: npm audit reported 0 known vulnerabilities after updating packages, as of the measured date. See npm-audit.json. This does not cover Maven or container images and is not a guarantee of security.
