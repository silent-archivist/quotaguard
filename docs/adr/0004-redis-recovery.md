# 0004 — Wait one shared window when quota history is uncertain

**Status** — Accepted for Phase 5. Extends [Redis coordination](0003-redis-coordination.md).

## Context

A missing grant set could indicate idle expiry, a first deployment or lost active grants. Local cooldowns cannot coordinate recovery across replicas. Restoring a Redis snapshot can also restore stale history.

## Decision

In the same Lua operation, keep a persistent hash named `quotaguard:guard:<key>` with the Redis process ID from `INFO server` (run_id), policy, last grant time, expected cardinality and recovery deadline. Check cardinality before pruning. Normal expiry is safe once the last grant has aged out. A policy mismatch fails closed.

Missing metadata, a changed run ID or missing active grants starts a shared wait of one policy window at detection. Return 503 during the wait without extending it on every request. The first subsequent acquisition prunes expired history and competes normally. This assumes a single authoritative writer and a trustworthy Redis clock.

## Consequences

An unused Redis quota also waits on first access. Idle grant sets expire as before. Retain one guard per configured key until operator retirement. Redis must permit INFO, HMGET and HSET in addition to the original script commands. Reading server info per acquisition adds work that should be included in load tests.

The check cannot detect every consistent rollback in the same Redis process, arbitrary record substitutions, split brain or a forward clock jump. Operators must fence writers and follow [manual recovery](../architecture/failure-scenarios.md) for those incidents.
