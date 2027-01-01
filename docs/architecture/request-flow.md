# Permit API

The production profile requires a bearer token with scope `quota:<quotaKey>`. See the [OpenAPI contract](../openapi.yaml). Both backends serve this JSON endpoint. The bundled configuration uses the key `example`.

```http
POST /api/v1/permits/acquire HTTP/1.1
Content-Type: application/json

{"quotaKey":"example"}
```

Accept one nonblank, case-sensitive configured key. Reject extra fields, including client-supplied limits and permit counts. Each call requests one permit.

| HTTP status | Example JSON body | Caller action |
|---|---|---|
| 200 | `{"allowed":true,"remaining":2,"retryAfterMs":0}` | Make one immediate provider attempt |
| 200 | `{"allowed":false,"remaining":0,"retryAfterMs":450}` | Skip the attempt and optionally retry acquisition later |
| 400 | `{"code":"INVALID_REQUEST"}` | Correct the request |
| 401 | Missing or invalid bearer token | Obtain a valid access token |
| 403 | Missing scope | Check quota permissions |
| 404 | `{"code":"UNKNOWN_QUOTA"}` | Check policy mapping |
| 503 | `{"code":"COORDINATION_UNAVAILABLE"}` | Fail closed on Redis errors or a shared recovery wait |

Both 200 responses represent completed decisions. Check the body before proceeding. A grant with zero remaining permits authorizes the current attempt. Remaining capacity is a snapshot and the delay is an estimate. Other callers can win the next permit.

```mermaid
sequenceDiagram
    participant C as Caller
    participant Q as QuotaGuard
    participant S as Grant history
    participant P as Provider
    C->>Q: Acquire one permit
    Q->>S: Decide atomically for key
    S-->>Q: Result
    alt Granted
        Q-->>C: Allowed
        C->>P: One outbound attempt
        P-->>C: Provider response
    else Exhausted
        Q-->>C: Denied with retry delay
    else Coordination failure
        Q-->>C: Unavailable
    end
```

## Retry ownership

Acquisition is non-idempotent. Disable transparent retries. A timeout may have consumed a permit. Never infer permission from a timeout or malformed response.

If retrying a denial, wait at least the returned delay plus randomized jitter. For a provider 429, respect any valid Retry-After and use bounded exponential backoff with jitter. Retry only when safe for that provider operation and within the caller's deadline and attempt budget. Acquire a fresh permit before every new provider attempt. See [failure handling](failure-scenarios.md).

### Per-request retry budget

The optional Java caller helper `RetryPolicy` counts the initial permit acquisition as attempt one. Supply a maximum acquisition count, a total elapsed-time budget and initial and maximum backoff in milliseconds. Each delay adds a random value from half to all of the current exponential backoff to the mandatory wait. Only the backoff component is capped. Stop when the next attempt cannot start before the deadline. The caller owns transport timeouts and must also check the deadline after waking.

### Provider 429 responses

Use `QuotaCaller` in a Java caller that owns both HTTP transports. The helper blocks the calling thread while waiting. It runs outside the permit API. Example with application-supplied callbacks:

```java
var caller = new QuotaCaller(new RetryPolicy(3, 5000, 100, 1000));
var response = caller.execute(this::acquirePermit, this::sendSafeGet, true);
```

Each callback receives the remaining milliseconds. The first must return a validated permit decision or throw on any ambiguous result or API error. The second returns a buffered JDK HTTP response. Configure both transports to respect the remaining time and disable independent retries. Pass true only for operations safe to repeat. Transport failures and interruptions propagate immediately.

Only a 429 permits a provider retry. Retry-After accepts integer seconds or an RFC 1123 date. Missing or malformed guidance uses the policy backoff. Every repeat starts with a fresh acquisition. The result holds the last provider response, including a final 429, or is empty if the provider was never called. Record provider outcomes in the callback since the permit service cannot observe them.
