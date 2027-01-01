# 0003 — Serialize rolling-window decisions in Redis

**Status** — Accepted for Phase 4

## Context

Per-process locks cannot protect the last permit across replicas. Independent reads and writes against shared storage leave a race between counting and recording grants.

## Decision

Select one backend at startup. In Redis mode, use the Boot-managed Jedis client to execute [one script](../../src/main/resources/acquire.lua) per acquisition on a single authoritative Redis writer. A direct client supplies pooling and script execution without a repository framework. Testcontainers runs the script against Redis during integration tests.

Each policy maps to one sorted set named `quotaguard:grants:<key>`. Redis supplies millisecond time. Scores are grant times and unique members preserve simultaneous grants. The script rejects time earlier than the newest retained grant, removes expired entries and returns a denial or inserts a grant and refreshes expiry. A denial never extends expiry.

## Consequences

Redis serializes script execution. Large bursts of expired records can increase latency for other keys. A failed call may already have spent a permit. Return 503 on coordination errors without local fallback.

All participants must share one writer, database and policy configuration. Use a dedicated database per environment. Keep live keys out of eviction and drain traffic before changing policy. Lost writes, independent writers and clock jumps can invalidate the limit. Phase 5 adds [recovery for detected history loss](0004-redis-recovery.md). Failover fencing remains an operational responsibility. Follow the [recovery procedure](../architecture/failure-scenarios.md).
