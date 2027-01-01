# Proposed system design

The [requirements](../requirements.md) define a single rolling quota per key. QuotaGuard decides whether a caller can proceed. The caller owns the provider connection, credentials, deadline and retry budget.

```mermaid
flowchart LR
    A[Caller A] -->|Acquire| Q1[QuotaGuard replica 1]
    B[Caller B] -->|Acquire| Q2[QuotaGuard replica 2]
    Q1 --> S[(Shared grant history)]
    Q2 --> S
    A -->|After grant| P[Provider]
    B -->|After grant| P
```

## Responsibilities

- The HTTP handler validates the request and maps the result to the [API contract](request-flow.md).
- The policy lookup resolves a configured key to its limit and window. Clients cannot supply limits. Replicas use the same immutable configuration. Drain traffic and wait a full previous window before replacing a policy or remapping a key.
- The decision engine owns time and grant history. Perform the entire decision atomically. Separate read and update calls would let two replicas spend the last permit.
- Only trusted internal clients are in scope. Before broader deployment, authenticate callers and authorize access to each quota key. A key identifies a budget and confers no access rights.

## One atomic decision

1. Read authoritative time once inside the operation. Use integer milliseconds.
2. Remove grants at or before the current time minus the window.
3. If the count is at the limit, deny. The retry delay is the oldest active grant time plus the window minus the current time.
4. Otherwise record one grant, including when several grants share a timestamp. Return the limit minus the updated count and zero delay.

## Implementation sequence

**Phase 2** will use a bounded, ordered collection per configured key, a per-key lock and an injectable monotonic time source. A restart loses local history. Use this implementation for single-process tests only.

**Phase 3** will expose the HTTP contract over that engine. The API does not make separate local engines safe to run together.

**Phase 4** will move the atomic operation and clock to shared storage. Redis is a candidate. A server-side script could prune, count and conditionally insert unique grant IDs ordered by timestamp. Expire idle history only after the newest grant has aged out. All replicas must consult the same authoritative writer. Never read a stale replica to authorize traffic.

The guarantee assumes a trustworthy clock, exclusive writer and intact history. Before distributed rollout, verify time behavior, failover fencing, eviction settings and recovery using the [failure scenarios](failure-scenarios.md). Reuse the same acceptance cases for both engines.

## Decisions

- [Service boundary](../adr/0001-service-architecture.md)
- [Rolling window algorithm](../adr/0002-rate-limiting-algorithm.md)
