# 0002 — Count grants in an exact rolling window

**Status** — Accepted for the Phase 2 in-memory engine

## Context

The [initial policy](../requirements.md) assumes a hard cap in every rolling interval. No specific provider contract has been supplied.

## Decision

Keep one timestamped entry per active grant and expire entries exactly one window after issuance. Atomically prune, check and record grants for each key.

Fixed windows allow bursts on both sides of a reset. A token bucket with capacity N and refill rate N per window can grant N immediately and grant more before the first window ends. Weighted window counters estimate usage near boundaries. Each can exceed the chosen rolling cap.

## Consequences

The oldest entry gives a precise next expiry. Memory scales with the number of active grants and pruning a large burst can increase decision latency. This policy permits an immediate burst up to the full limit. Revisit it if a provider specifies refill rates, fixed resets or separate burst constraints.
