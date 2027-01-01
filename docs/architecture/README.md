# Architecture

QuotaGuard currently runs as one Spring Boot application with a permit API and an Actuator health endpoint.
The in-memory engine enforces configured quotas per process. It requires no external services. Each replica has independent state.

## Phase 1 design

- [Requirements and acceptance examples](../requirements.md)
- [System design](system-design.md)
- [Permit API and request flow](request-flow.md)
- [Failure scenarios and recovery](failure-scenarios.md)
- [Architecture decisions](../adr/)
