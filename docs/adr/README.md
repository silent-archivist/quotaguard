# Architecture decision records

Use one Markdown file per significant decision. Start at `0001`, increment the number and add a short descriptive title, as in `NNNN-short-title.md`.

- **Status** — Proposed, accepted, rejected or superseded.
- **Context** — What problem and constraints led to the decision?
- **Decision** — What did we choose, which alternatives did we consider and why?
- **Consequences** — What benefits, costs and failure modes follow?

When replacing an accepted decision, link the old and new records in both directions.

## Decisions

- [0001 — Coordinate permits through a standalone service](0001-service-architecture.md)
- [0002 — Count grants in an exact rolling window](0002-rate-limiting-algorithm.md)
- [0003 — Redis coordination](0003-redis-coordination.md)
- [0004 — Redis history recovery](0004-redis-recovery.md)
- [0005 — Production access](0005-production-access.md)
