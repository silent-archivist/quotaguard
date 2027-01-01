# Local observability

Build the application first. The optional Compose overlay runs the packaged JAR under Java 17 with Redis, Prometheus and Grafana. Stop any other processes using ports 8080, 6379, 9090 or 3000. Run these commands from the repository root.

```sh
./mvnw clean verify
docker compose -f compose.yaml -f compose.monitoring.yaml up -d
curl -i http://localhost:8080/actuator/health/readiness
```

Open the [Grafana dashboard](http://localhost:3000/d/quotaguard/quotaguard), [Prometheus targets](http://localhost:9090/targets) and [alert rules](http://localhost:9090/alerts). All published ports bind to loopback. Grafana allows anonymous viewers. Use this setup only on a trusted development machine. Keep Actuator and monitoring endpoints private in deployments.

## Generate sample traffic

Wait for a successful Prometheus scrape, then run the following in a shell. The first request can return 503 while a new Redis quota initializes. After the wait, the burst should include grants and denials.

```sh
acquire_example() {
  curl -sS -H 'Content-Type: application/json' -d '{"quotaKey":"example"}' \
    http://localhost:8080/api/v1/permits/acquire
  echo
}
acquire_example
sleep 2
for i in 1 2 3 4 5; do acquire_example; done
```

Prometheus scrapes every five seconds. The dashboard uses one-minute rates. Latency is a histogram estimate and can be empty during idle periods. The sample traffic is a functional check only.

## Signals

| Signal | Interpretation |
|---|---|
| `quotaguard_permits_total{outcome}` | API requests by granted, denied, invalid, unknown or unavailable outcome. Grants and denials both return HTTP 200 |
| `quotaguard_acquisition_seconds` | Histogram of time inside the limiter call, including unknown keys and errors. Excludes JSON validation and HTTP transport |
| `quotaguard_coordination_failures_total{cause}` | HTTP 503 responses from Redis client or script errors, including recovery waits (`redis`), or a local circuit rejection (`circuit`) |
| `quotaguard_redis_circuit{state}` | Redis mode only. One of closed, open or half_open is active per replica. After cooldown the next valid request starts the probe |
| `/actuator/health/readiness` | Includes Redis PING in Redis mode. Cannot establish per-key grant readiness or Lua permissions |
| `/actuator/health/liveness` | Process health independent of Redis availability |

Only the API records permit outcomes. Caller-owned HTTP 429 responses remain outside this service. Metric labels use fixed categories. JSON console logs include previous and current circuit states without logging request bodies. The breaker changes state on requests, so an idle open circuit may persist after connectivity returns.

The [alert rules](alerts.yml) evaluate scrape failure, prolonged open circuits and repeated coordination failures. Durations are local defaults to tune against actual traffic. Prometheus displays alert states locally. No notification receiver is configured.

## Shut down

```sh
docker compose -f compose.yaml -f compose.monitoring.yaml down
```

Redis data persists in its named volume. Treat dashboard history as disposable. Rebuild and recreate the app after changing the JAR.
