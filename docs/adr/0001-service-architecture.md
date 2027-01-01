# 0001 — Coordinate permits through a standalone service

**Status** — Accepted for the HTTP service boundary. Shared storage remains planned.

## Context

Multiple service instances share one provider budget. A local counter per instance multiplies the available allowance as instances scale.

## Decision

Use a synchronous internal HTTP service for permit decisions. Every replica consults the same authoritative grant history. Callers retain credentials and perform outbound requests. Deny progress when coordination is uncertain.

An embedded library backed by shared storage could save a network hop but would distribute coordination logic and storage access across clients. A proxy could enforce outbound routing more directly but would also handle provider payloads and credentials.

## Consequences

Clients can share a policy across languages. Each attempt incurs a network round trip and depends on service availability. Callers must integrate consistently. Bypassing the service defeats enforcement. See the [request flow](../architecture/request-flow.md).
