# Permit API benchmark

The runner starts two copies of the packaged JAR on ephemeral loopback ports and one disposable Redis container. It pauses only the container it creates. It does not send provider requests. Run on a local Docker host with a trusted development configuration, Python 3.10+, Java 17+ and Docker access. Leave enough resources for two JVMs and Redis.

From the repository root, run

```sh
./mvnw clean verify
python3 -B -m unittest discover -s benchmarks
python3 -B benchmarks/run.py
```

If using Colima, start it first. Set `DOCKER_HOST=unix://$HOME/.colima/default/docker.sock` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` in the Maven environment so the integration suite can find Docker. Check the skipped test count.

The runner writes replica logs and a successful run's `results.json` to `target/benchmark/`. Save results before running Maven clean. Use `--seconds 5` for a shorter smoke run. This changes only the two sustained workloads.

## Workloads

All workers use one key with 20 grants per rolling 1,000 ms, the default Redis timeouts and breaker, and a 256 MiB maximum Java heap per replica. The runner checks both health endpoints, triggers the initial Redis safety wait, then allows 1.2 seconds for it to expire.

1. **Single and dual** — Eight closed-loop workers share one replica, then split evenly across two. Each scenario gets three seconds of warmup, 1.2 seconds of idle time and a 30-second measurement by default. Both JVMs stay up throughout. The first JVM is warmer during the second run.
2. **Burst** — Forty synchronized workers send one request each across both replicas. Require completion in less than one window with exactly 20 grants.
3. **Audit** — Eight workers across two replicas for five seconds. Collect Redis grant IDs and server timestamps with repeated sorted-set snapshots, deduplicate by ID and reconcile with HTTP grants. Abort if the counts differ. For every sorted grant at index i ≥ 20, flag a violation if its timestamp minus that at i − 20 is less than 1,000 ms. An exact 1,000 ms difference is permitted. This checks the audit interval only.
4. **Outage and recovery** — Pause the isolated Redis container, send requests for two seconds and require every response to be HTTP 503. Resume Redis, allow 5.5 seconds for circuit cooldown and release eight concurrent requests. During this transition, each replica can admit a single probe while rejecting peers with HTTP 503. Require at least two grants and no quota denials across that wave. Immediately run three more seconds across both replicas with zero tolerance for 503 responses. This checks restored service after the wait. It does not estimate minimum recovery time. A pause preserves history. State loss and process restarts have separate integration checks.

## Interpretation

Each worker keeps one HTTP connection and begins a new acquisition after decoding the previous response. The first request includes connection setup. Reported requests per second include denials. Latency uses a monotonic client clock from before sending until after response validation. Percentiles use nearest rank. Unexpected statuses, transport errors, invalid decisions and unexpected unavailability fail the run.

The driver, JVMs and Docker VM share hardware. A closed-loop client slows down as responses get slower, so the results do not establish peak capacity or an open-loop latency SLO. Most successful responses in this workload are denials. The audit adds Redis reads, and the outage workload includes local circuit rejections. Keep these separate from the sustained comparison.

See the [recorded local run](results.md) for environment details and observations.
