# Deployment and operations

The production image runs Java 17 as UID 10001 with the `prod` profile. The standalone Compose deployment mounts a read-only root filesystem and publishes HTTP on loopback. Supply an existing Redis writer, identity provider and TLS termination. Keep the upstream connection private. Do not expose the development monitoring stack or the default profile to external clients.

## Verify the image locally

From the repository root with Docker, Compose 2.24.4 or later, Java, Bash, curl and OpenSSL available, run

```sh
./mvnw clean verify
docker build -t quotaguard:phase8-check .
bash scripts/smoke-prod.sh
```

The smoke test creates a temporary signing key, Redis container and isolated application. It checks health, authentication, authorization, first-use recovery, a grant and authorized scraping. It removes test credentials and containers on exit. The temporary key belongs only to the test.

## Configure a deployment

| Compose variable | Required value |
|---|---|
| `QG_KEY_FILE` | Absolute path to the issuer's RSA public key in PEM format with a BEGIN PUBLIC KEY header |
| `QG_REDIS_FILE` | Absolute path to a file containing only the Redis URI, reachable from the container. Use an authenticated TLS endpoint with a trusted certificate outside isolated tests |
| `QG_ISSUER` | Exact access token issuer |
| `QG_AUDIENCE` | Intended audience of the permit service |
| `QG_QUOTA_KEY` | Stable policy identifier using letters, digits, periods, underscores or hyphens |
| `QG_LIMIT` | Positive number of grants |
| `QG_WINDOW_MS` | Positive rolling window in milliseconds |

Mount files readable by the container user and restrict credential access on the host. Store credentials outside the build context. Compose maps the public key to `QG_PUBLIC_KEY` and imports the Redis URI as `QG_REDIS_URI` from the secret directory. The template supplies one policy. For several policies, override the complete indexed configuration on every replica.

After exporting the variables and verifying the JAR, run

```sh
docker build -t quotaguard:local .
docker compose -f compose.prod.yaml up --no-build -d
curl -fsS http://127.0.0.1:8080/actuator/health/readiness
```

Provision RS256 access tokens with issuer, audience, expiration and a space-delimited scope claim. Send them as bearer tokens. For the orders quota, grant `quota:orders`. Use a separate `metrics.read` credential for the scraper. Keep signing keys at the issuer. Do not give the application a provider API key.

## Rollout and rollback

1. Verify all replicas use identical policies and one authoritative writer with no eviction. Follow [policy migration](architecture/failure-scenarios.md#policy-migration) before changing a key or limit.
2. Retain the previous verified image digest and configuration. Route a small share of traffic to the new version after readiness passes. Use a dedicated test key for synthetic acquisitions because a successful probe consumes quota.
3. Check [metrics](../monitoring/README.md) and HTTP errors. A new Redis key returns 503 for one window from first use. A readiness check never initializes the key.
4. On regression, drain the affected replicas, restore the previous compatible image and configuration, and repeat health checks. Keep the shared grant history intact. Stop this Compose deployment with `docker compose -f compose.prod.yaml down`.

## Incident checks

- **401** — Check issuer, audience, expiration, clock and the mounted verification key. A key change requires restarting replicas. This profile trusts one key at a time. Coordinate signing cutover with clients.
- **403** — Check the exact case-sensitive scope. Retrying the same credentials cannot resolve missing access.
- **503** — Check Redis reachability, circuit state, consistency of policy configuration and the [recovery guard](adr/0004-redis-recovery.md). Follow [manual recovery](architecture/failure-scenarios.md#when-history-cannot-be-trusted) for suspected split brain or rollback. Never switch replicas to memory to bypass an outage.
- **Provider 429** — Investigate other API key users and mismatched provider limits. Apply [caller retry guidance](architecture/request-flow.md#provider-429-responses).

Before a public rollout, validate TLS, edge request limits, issuer rotation, Redis failover fencing, alert delivery and workload capacity in the target environment. The repository smoke test covers a single local writer.
