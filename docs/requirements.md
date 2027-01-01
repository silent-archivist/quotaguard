# Shared quota requirements

Phase 1 defines the proposed first release. Phase 3 exposes the permit API and health endpoint with process-local state.

## Scope and assumptions

Assume a provider allows at most **N requests in any rolling W milliseconds** for one shared credential. This is a design assumption to check against each provider's contract. A provider with a daily reset, refillable burst allowance or several overlapping limits needs separate policy work.

The unit of accounting is one granted permit. For each quota key and decision time t, at most N grants may fall in **(t − W, t]**. A grant exactly W milliseconds old has expired. All N grants may occur at once. The rule limits grant times, so network delays, delayed use, bypass traffic and provider-specific rules can still cause HTTP 429 responses.

## Functional requirements

1. Operators map each provider quota to one stable, opaque key. Every caller sharing that quota uses the same key. Distinct keys have independent budgets. Keep provider credentials with the caller.
2. Configure a static set of policies at startup. Each has a unique key, positive integer limit and positive integer window in milliseconds. Reject invalid or duplicate definitions before serving traffic. All replicas must agree on the policy.
3. A trusted caller requests one permit immediately before each outbound attempt. Only a positive decision authorizes one attempt. A grant consumes capacity immediately, even if unused. No refunds, advance reservations, queues or automatic retries.
4. Return the decision, remaining capacity at that instant and earliest retry delay. Reject malformed requests and unknown keys without creating state. See the [wire contract](architecture/request-flow.md).
5. Fail closed on uncertainty. Callers must skip the provider request if authorization is missing, ambiguous or expired by their own request deadline.

## Operational requirements

- Serialize decisions for a given key across all participating instances. The Phase 2 in-memory prototype guarantees this only within one process.
- Bound retained grant records by the sum of configured limits. Reject arbitrary keys before allocating state.
- Make one decision within the caller's deadline or fail closed. Never wait for quota to replenish inside the service.
- Distinguish grants, denials, invalid requests and coordination errors in telemetry. Measure decision latency without recording credentials or using arbitrary input as metric labels.
- Use deterministic clock and concurrency tests. Establish latency and throughput targets only after measuring representative workloads.

## Acceptance examples

Use separate fixtures with a limit of three grants per 1,000 ms unless stated otherwise.

| Scenario | Expected result |
|---|---|
| Four requests at time 0 for A | Three grants with 2, 1, 0 remaining, then denial with a 1,000 ms delay |
| A granted at 0, 200 and 500 ms | Deny at 999 ms with 1 ms delay. Grant one at 1,000 ms and deny the next until 1,200 ms |
| A exhausted, B unused | B can still acquire three permits |
| Twenty simultaneous attempts for A at a frozen time | Exactly three grants and seventeen denials with healthy coordination, including across replicas in the distributed phase |
| Unknown key or malformed input | Client error, no budget change |
| Decision lost after a grant | Caller sends nothing. The grant remains counted |
| Shared state inaccessible | No outbound call and no local fallback |

See the [failure scenarios](architecture/failure-scenarios.md) for recovery tests. Fairness between callers, weighted costs, public access, live policy changes and provider traffic proxying are outside this release.
