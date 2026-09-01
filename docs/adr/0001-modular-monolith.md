# ADR 0001: Modular monolith for the MVP

- Status: accepted
- Date: 2026-08-31

## Context

The project must demonstrate continuous ingestion, caching, persistence, APIs,
and real-time distribution while remaining straightforward to evaluate and run
locally.

## Decision

Use a single Spring Boot backend organized into domain-oriented modules. All
users share the same Binance ingestion path, and the browser receives data from
the same service through REST and STOMP.

## Consequences

- one process and one deployment flow;
- short candle-and-checkpoint transactions without distributed coordination;
- lower operational cost for a portfolio project;
- SimpleBroker supports one instance but does not scale horizontally;
- any future separation must preserve the existing event contracts and storage
  interfaces.

Microservices, Kafka, and an external broker will not be added until a measured
need exists for scale, isolation, or raw-event retention.

