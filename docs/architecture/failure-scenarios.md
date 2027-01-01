# Failure scenarios and recovery

The default is **fail closed**. This protects the shared budget at the cost of stopping participating traffic during coordination outages. The table covers implemented checks and planned recovery tests for the [system design](system-design.md).

| Fault to inject | Expected behavior and verification |
|---|---|
| Race for the last permit across replicas | Exactly one caller succeeds. Count grants across all replicas |
| Caller crashes after acquisition | Keep the grant until expiry. Verify no early refund |
| Drop the response after recording a grant | Caller makes no provider request. A fresh acquisition sees reduced capacity |
| Pause Redis beyond the socket timeout | Fail closed. After Redis resumes, a fresh request still observes earlier grants. Covered by the Redis integration suite |
| Repeated connection failures | Open the local circuit across keys to limit pressure on Redis. Other replicas track their own failures. Allow one acquisition after cooldown. Ignore late results from earlier calls when updating breaker state |
| Disconnect a replica from storage | Return 503 when possible. Confirm there is no local allowance and no provider call |
| Restart an application replica with healthy shared storage | New replica sees existing grants. Exhausted keys stay exhausted |
| Lose recent history, evict an active key or promote a stale writer | Suspend affected traffic and follow the recovery procedure below |
| Detect clock regression or an unsafe forward jump | Stop grants until time and history can be trusted. Verify grants cannot expire early |
| Start replicas with conflicting policy definitions | Block rollout before routing traffic to the new configuration |
| Provider responds with 429 despite a grant | Keep the debit, record the event and follow the [retry rules](request-flow.md). Investigate policy mismatch and bypass traffic |

## Automatic recovery

The [shared recovery guard](../adr/0004-redis-recovery.md) returns HTTP 503 for one window from detection of missing active grants, missing metadata or a new Redis process. This includes first access to a new quota. A 503 never authorizes an outbound request. Application health alone does not indicate readiness for a given quota.

## Policy migration

Drain every replica using the affected key, fence old writers and wait out the entire old policy window. With acquisitions still stopped, retire only the affected key's `quotaguard:guard:<key>` and `quotaguard:grants:<key>` entries in the dedicated database. Deploy identical settings on every replica. Allow for the new first-use wait. Conflicting settings against an existing guard return 503.

## When history cannot be trusted

A missing key alone cannot distinguish an unused quota from lost history. Prevent eviction of live records and require an explicit readiness check after a storage restart or failover. If an old writer might still issue grants, isolate it before recovery.

Resume when one writer has verified complete history and a reliable clock. Otherwise block all affected acquisitions for a full policy window measured from the last possible grant using a reliable elapsed-time source. If that time is unknown, start the wait after confirming all writers have stopped. Reinitialize the affected history before reopening traffic.

Undetected data loss, clock errors or concurrent independent writers can invalidate the guarantee. Demonstrating safe fault detection and recovery is a prerequisite for claiming distributed correctness.
