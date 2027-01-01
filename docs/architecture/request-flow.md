# Permit API

Phase 3 serves the following JSON endpoint with an in-memory limiter. The bundled configuration uses the key `example`.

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
| 404 | `{"code":"UNKNOWN_QUOTA"}` | Check policy mapping |

The distributed phase reserves HTTP 503 with `{"code":"COORDINATION_UNAVAILABLE"}` for storage outages. The local engine has no external coordinator. Treat all unexpected responses as failures.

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
    else Coordination failure (planned)
        Q-->>C: Unavailable
    end
```

## Retry ownership

Acquisition is non-idempotent. Disable transparent retries. A timeout may have consumed a permit. Never infer permission from a timeout or malformed response.

If retrying a denial, wait at least the returned delay plus randomized jitter. For a provider 429, respect any valid Retry-After and use bounded exponential backoff with jitter. Retry only when safe for that provider operation and within the caller's deadline and attempt budget. Acquire a fresh permit before every new provider attempt. See [failure handling](failure-scenarios.md).
