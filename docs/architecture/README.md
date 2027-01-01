# Architecture

QuotaGuard currently runs as one Spring Boot application with an Actuator health endpoint.
It has no quota coordination, storage or external service dependencies at runtime.

As coordination is implemented, document how requests flow across instances, where quota state lives and what happens when a dependency fails. Link design choices to the relevant [decision records](../adr/).
