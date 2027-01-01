# Architecture

QuotaGuard currently runs as one Spring Boot application with an Actuator health endpoint.
It has no quota coordination, storage or external service dependencies at runtime.

## Phase 1 design

- [Requirements and acceptance examples](../requirements.md)
- [System design](system-design.md)
- [Permit API and request flow](request-flow.md)
- [Failure scenarios and recovery](failure-scenarios.md)
- [Architecture decisions](../adr/)
