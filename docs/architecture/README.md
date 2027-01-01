# Architecture

QuotaGuard currently runs as one Spring Boot application with a permit API and an Actuator health endpoint.
The default memory backend has independent state per process. Redis mode [coordinates grants across replicas](../adr/0003-redis-coordination.md).

## Design and operations

- [Deployment and operations](../operations.md)
- [OpenAPI contract](../openapi.yaml)

- [Requirements and acceptance examples](../requirements.md)
- [System design](system-design.md)
- [Permit API and request flow](request-flow.md)
- [Failure scenarios and recovery](failure-scenarios.md)
- [Architecture decisions](../adr/)
