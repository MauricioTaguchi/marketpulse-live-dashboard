# ADR 0002: Durable PostgreSQL and Redis for hot state

- Status: accepted
- Date: 2026-08-31

## Context

Trades and ticker updates can arrive at high frequency. Persisting every event
synchronously in PostgreSQL would increase write load and storage requirements
without supporting a need in the MVP's charts or KPIs.

## Decision

- PostgreSQL is the source of truth for closed candles and checkpoints.
- Redis stores snapshots and the current candle with TTLs.
- Local memory retains the latest state while Redis is degraded.
- Recent trades remain in bounded buffers and are not durable history in the
  MVP.

## Consequences

- historical queries remain small and predictable;
- the dashboard remains live when the cache fails, within the limits of a
  single instance;
- cache expiration is never converted into a zero price;
- analyses that require raw trades will need a new retention policy and a
  durable queue before they can be added.

