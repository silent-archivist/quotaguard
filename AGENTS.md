# Working on QuotaGuard

QuotaGuard aims to coordinate outbound API requests across service instances sharing a single provider quota. Phase 0 establishes the Spring Boot baseline. Keep rate limiting, business logic, Redis, PostgreSQL and other infrastructure out of this phase.

## Engineering guidelines

- Target Java 17. Keep code readable and follow SOLID principles. Prefer small classes with clear responsibilities and introduce abstractions only when they solve a concrete problem.
- Use constructor injection and explicit Java code. Do not use Lombok.
- Keep changes small and reviewable. Explain why a new dependency is necessary before adding it.
- Explain significant decisions and trade-offs in the change summary. Record lasting architectural decisions in [docs/adr](docs/adr/).
- Keep documentation aligned with implemented behavior. Report performance figures only with reproducible measurements and test conditions.

## Verification and Git

- Use the Maven Wrapper. Run `./mvnw clean verify` before handing off code changes and add focused tests for changed behavior.
- For startup or configuration changes, start the app and check `GET /actuator/health` for HTTP 200 and status `UP`. Stop any server you started.
- Report checks performed and any gaps. Preserve unrelated work. Obtain explicit approval before committing or pushing.
