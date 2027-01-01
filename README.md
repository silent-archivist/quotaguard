# QuotaGuard

QuotaGuard coordinates outbound requests from services sharing a third-party API quota. Before each outbound attempt, a caller requests one permit. A Redis script serializes decisions across replicas and enforces an exact rolling limit on grant times.

[API contract](docs/openapi.yaml) · [Architecture](docs/architecture/system-design.md) · [Deploy](docs/operations.md) · [Monitor](monitoring/README.md) · [Benchmarks](benchmarks/results.md)

```mermaid
flowchart LR
    A[Caller A] -->|Acquire| Q1[QuotaGuard 1]
    B[Caller B] -->|Acquire| Q2[QuotaGuard 2]
    Q1 --> R[(Redis writer)]
    Q2 --> R
    A -->|After grant| P[Provider]
    B -->|After grant| P
```

The default local profile runs in memory on loopback. The production image requires Redis and scoped JWT access tokens. The [deployment guide](docs/operations.md) covers image verification, configuration, rollout and incident response.

## The problem

When several service instances use one API key, the provider counts their requests together. Each instance can stay within its own local limit while their combined traffic exceeds the shared quota. If every instance retries after receiving HTTP 429, the resulting burst can prolong the outage.

## Objectives

- Coordinate outbound requests against a shared quota across service instances.
- Reduce quota-related HTTP 429 responses and prevent synchronized retries.
- Make quota decisions observable and verify behavior under concurrent traffic.

## Local setup

Use a JDK targeting Java 17 (JDK 17 is the CI baseline). The Maven Wrapper supplies Maven 3.10.2. The first build needs network access to download Maven and dependencies. Default startup needs no external services or API keys. Redis integration tests use Testcontainers and are skipped when Docker is unavailable.

The application uses Spring Boot 4.2.1 with Spring Web MVC, Validation and Actuator.

From the repository root, run the tests and package the application.

```sh
./mvnw clean verify
```

Start the packaged application.

```sh
java -jar target/quotaguard-0.0.1-SNAPSHOT.jar
```

For development, you can also use `./mvnw spring-boot:run`. On Windows, replace `./mvnw` with `.\mvnw.cmd`.

### Health check

In a second terminal, run

```sh
curl -i http://localhost:8080/actuator/health
```

Expect HTTP 200 and a JSON response with `"status":"UP"`. Press Ctrl+C in the server terminal to stop the application.

## Observability

Scrape `/actuator/prometheus` for permit outcomes, acquisition latency, coordination failures and Redis circuit state. Use `/actuator/health/readiness` to check dependencies and `/actuator/health/liveness` to check the application independently. Console logs are JSON.

The [monitoring guide](monitoring/README.md) includes an optional local Prometheus and Grafana stack, dashboard, sample requests and alert rules.

## Share a quota across two instances

Use Docker Compose for local Redis. Start the first application with the packaged JAR.

```sh
docker compose up -d --wait
java -jar target/quotaguard-0.0.1-SNAPSHOT.jar --quotaguard.backend=redis --server.port=8080
```

In another terminal, start the second instance.

```sh
java -jar target/quotaguard-0.0.1-SNAPSHOT.jar --quotaguard.backend=redis --server.port=8081
```

Both use `quotaguard.redis-uri=redis://localhost:6379` by default. **On first Redis use, the first request starts a safety wait and returns 503.** Wait one policy window (one second for the example), then alternate ports in the request below. Four attempts within one second against an unused example quota share three grants. A coordination failure returns HTTP 503. Actuator readiness checks Redis connectivity independently of quota availability.

Stop both applications with Ctrl+C and run `docker compose down`. Compose retains the Redis volume. Use identical policies and a dedicated database across participating replicas. See [Redis coordination](docs/adr/0003-redis-coordination.md) for recovery limits.

### Redis timeouts

Set `quotaguard.redis-timeout-ms` to a positive integer (default 500). The value applies separately to waiting for a pooled connection, establishing a connection and reading a socket response. Choose a value that leaves room for these steps within the caller's overall deadline.

On timeout the API responds with HTTP 503 and skips local fallback. A lost response may still have consumed a permit. The service never automatically retries the acquisition. Redis retains grant history across a temporary client disconnect. See [failure scenarios](docs/architecture/failure-scenarios.md) for recovery after data loss.

### Redis circuit breaker

Each application instance shares one circuit breaker across its Redis quotas. Both settings require positive integers.

| Property | Default | Meaning |
|---|---:|---|
| `quotaguard.redis-failure-threshold` | 3 | Consecutive connection failures before opening |
| `quotaguard.redis-cooldown-ms` | 5000 | Time to wait before admitting one recovery request |

During cooldown, valid acquisitions return HTTP 503 without contacting Redis. The first valid request after cooldown performs a real acquisition. It can spend a permit. Other requests receive 503 until it finishes. A connection failure restarts cooldown. A normal decision, including a denial, restores access. Redis script errors still return 503 for the affected request but do not count as connectivity failures.

## Acquire a permit

With the application running, request one permit for the bundled example key.

```sh
curl -i http://localhost:8080/api/v1/permits/acquire \
  -H 'Content-Type: application/json' \
  -d '{"quotaKey":"example"}'
```

The first request against a ready, unused quota returns HTTP 200 with this body.

```json
{"allowed":true,"remaining":2,"retryAfterMs":0}
```

**Check `allowed` before calling the provider.** A denial also returns HTTP 200. Only an explicit grant authorizes an attempt. Each request can consume capacity, so disable automatic retries. See the [API contract](docs/architecture/request-flow.md) for error codes and retry guidance.

This example uses local anonymous access. In production, send a bearer token with the exact scope `quota:example` for this key.

### Caller retries

The optional [Java caller helper](src/main/java/com/sudhanshu/quotaguard/client/QuotaCaller.java) applies attempt and time budgets, jitter and provider Retry-After guidance. It requires your own permit and provider callbacks. See the [usage example](docs/architecture/request-flow.md#provider-429-responses). The service never calls the provider directly.

## Local quota policies

The bundled example in [application.properties](src/main/resources/application.properties) allows three grants in any rolling 1,000 ms.

```properties
quotaguard.policies[0].key=example
quotaguard.policies[0].limit=3
quotaguard.policies[0].window-ms=1000
```

Configure additional policies with consecutive indices starting at 1. Use unique, case-sensitive identifiers and positive integer limits and windows. Supply the full list when overriding configuration. Restarting an application clears only its in-memory history. Before changing shared policies, follow the [policy migration procedure](docs/architecture/failure-scenarios.md#policy-migration).

Inject the singleton `RateLimiter` and call `acquire("example")` once per attempt. A grant consumes one permit immediately. The first three calls at the same instant report 2, 1 and 0 remaining. A fourth returns `allowed=false` and `retryAfterMs=1000`. The delay is an estimate, with no reservation. Blank or null keys raise `IllegalArgumentException` and unknown keys raise `NoSuchElementException`.

## Performance and load testing

The [benchmark runner](benchmarks/README.md) exercises one and two replicas, a concurrent burst, rolling-window correctness and Redis outage recovery. It creates its own disposable Redis container and leaves any existing application stack alone. See the [local measurements](benchmarks/results.md) for the workload, latency percentiles and limitations.

## Repository guide

- [Application](src/main/) contains the Spring Boot entry point and configuration.
- [Tests](src/test/) cover HTTP requests, startup, configuration, expiry boundaries, independent keys and concurrent acquisition.
- [Requirements](docs/requirements.md) define the quota policy and acceptance examples.
- [Architecture](docs/architecture/) covers the service, API and failure handling.
- [Decision records](docs/adr/) document significant design choices.
- [CI](.github/workflows/ci.yml) runs Maven verification on pushes and pull requests to `main`.

## License

[Apache License 2.0](LICENSE)
