# Local permit API measurements

Measured on 2027-01-01 against application commit `63a647a`, using the [default runner](README.md). One local run, eight closed-loop clients, a shared quota of 20 grants per rolling second and 30 seconds per sustained workload. Both JVMs ran on the host. Only one received traffic during the single-replica measurement.

## Environment

- Apple M4, 10 CPU cores, 16 GiB RAM, macOS 15.6
- OpenJDK 25.0.2, Java 17 compilation target, 256 MiB maximum heap per JVM
- Python 3.14.3 standard-library HTTP client on the same machine
- Colima VM with 2 CPUs and 2,053,644,288 bytes of RAM
- Redis 7.4 Alpine, append-only persistence and no eviction, image digest `sha256:7f7d30b7fdd09467bac58198a1f166dd69789d348d4fe859cccb20e0cf287fbe`
- Loopback HTTP, Docker port forwarding to Redis, no monitoring stack or external provider

## Observations

| Scenario | Seconds | Requests | Grants | Denials | HTTP 503 | Requests/s | P50 ms | P95 ms | P99 ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| Single | 30.0006 | 333,450 | 600 | 332,850 | 0 | 11,114.8 | 0.652 | 1.191 | 1.833 |
| Dual | 30.0006 | 279,326 | 600 | 278,726 | 0 | 9,310.7 | 0.766 | 1.514 | 2.182 |
| Burst | 0.0347 | 40 | 20 | 20 | 0 | 1,151.7 | 30.269 | 33.650 | 34.132 |
| Audit | 5.0007 | 47,279 | 100 | 47,179 | 0 | 9,454.5 | 0.726 | 1.600 | 2.657 |
| Outage | 2.0006 | 6,606 | 0 | 0 | 6,606 | 3,302.0 | 1.046 | 2.194 | 3.156 |
| Transition | 0.0113 | 8 | 2 | 0 | 6 | 707.9 | 5.161 | 11.062 | 11.062 |
| Recovered | 3.0004 | 33,066 | 60 | 33,006 | 0 | 11,020.4 | 0.665 | 1.184 | 1.603 |

Both sustained workloads granted 600 permits. The two-replica workload processed fewer requests per second and had higher tail latency in this run. The host, client and Redis resources were shared. These results alone cannot identify a bottleneck or predict scaling on separate machines. The short burst and transition rates are especially sensitive to startup and scheduling.

The burst consumed exactly 20 permits across both replicas. The five-second audit reconciled all 100 HTTP grants against distinct Redis timestamps and detected **zero rolling-window violations**. This is a bounded observation of the audit workload.

All 6,606 requests during the Redis pause failed closed. In the first experiment the runner treated the first post-cooldown wave as steady traffic and failed on 10 HTTP 503 responses. Logs showed both circuits entering half-open and then closing. The revised runner measures that transition separately. The table reports the complete repeat run. Two requests succeeded during the transition, six received HTTP 503, and the following three seconds recorded no HTTP 503 responses. The application code was unchanged between experiments.
