# 0005 — Authorize quota consumption with scoped access tokens

**Status** — Accepted

## Context

Anyone able to acquire a permit can spend a shared budget. A policy name alone cannot identify an authorized caller.

## Decision

The production profile uses [Spring Security OAuth2 Resource Server](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html) with a mounted RSA verification key, issuer, audience and required expiration. Authenticate before processing permits and check the exact quota scope before calling the limiter. Separate scrape credentials from permit scopes. Keep health probes accessible on the internal network. Use stateless bearer authentication without cookie sessions.

## Consequences

Local verification avoids a network call to the identity provider on each acquisition. With one verification key, rotation requires a coordinated rollout. Clients own token renewal. The development profile remains anonymous on loopback. The production image selects the secured profile and requires shared Redis. See the [deployment guide](../operations.md).
