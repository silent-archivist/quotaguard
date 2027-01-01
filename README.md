# QuotaGuard

QuotaGuard is a backend engineering project for distributed outbound API rate limiting.

**Phase 1 — Requirements and system design.** The Spring Boot application starts and exposes a health endpoint. Request coordination and rate limiting are planned.

## The problem

When several service instances use one API key, the provider counts their requests together. Each instance can stay within its own local limit while their combined traffic exceeds the shared quota. If every instance retries after receiving HTTP 429, the resulting burst can prolong the outage.

## Objectives

- Coordinate outbound requests against a shared quota across service instances.
- Reduce quota-related HTTP 429 responses and prevent synchronized retries.
- Make quota decisions observable and verify behavior under concurrent traffic.

## Local setup

Use a JDK targeting Java 17 (JDK 17 is the CI baseline). The Maven Wrapper supplies Maven 3.10.2. The first build needs network access to download Maven and dependencies. No external services or API keys are required.

The application uses Spring Boot 4.2.1 with Spring Web MVC, Validation and Actuator.

From the repository root, run the tests and package the application.

```sh
./mvnw clean verify
```

Start the packaged application.

```sh
java -jar target/quotaguard-0.0.1-SNAPSHOT.jar
```

For development, you can also use `./mvnw spring-boot:run`. On Windows, replace `./mvnw` with `.\mvnw.cmd`.

### Health check

In a second terminal, run

```sh
curl -i http://localhost:8080/actuator/health
```

Expect HTTP 200 and a JSON response with `"status":"UP"`. Press Ctrl+C in the server terminal to stop the application.

## Repository guide

- [Application](src/main/) contains the Spring Boot entry point and configuration.
- [Tests](src/test/) currently verify that the application context loads.
- [Requirements](docs/requirements.md) define the proposed quota policy and acceptance examples.
- [Architecture](docs/architecture/) covers the proposed service, API and failure handling.
- [Decision records](docs/adr/) document significant design choices.
- [CI](.github/workflows/ci.yml) runs Maven verification on pushes and pull requests to `main`.

## License

[Apache License 2.0](LICENSE)
