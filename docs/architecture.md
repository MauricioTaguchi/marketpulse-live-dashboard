# MarketPulse architecture

The Java service receives market events from Binance Spot or the local demo
feed. React loads the initial state over REST and listens for changes over
WebSocket/STOMP. Redis holds recent state. PostgreSQL stores closed candles
and checkpoints so historical queries survive a restart.

The latency chart measures time from the source event to arrival at the
backend. The p95 uses a rolling five-minute sample. WebSocket delivery,
browser queues and rendering add further delay before a price appears on
screen.

## Live data flow

```mermaid
flowchart LR
    A["Binance WS"] --> B["Java ingestion"]
    R["Binance REST"] --> B
    B --> C["Normalization and deduplication"]
    C --> D["Redis: hot state"]
    C --> E["PostgreSQL: closed candles"]
    E --> P["Forecast engine"]
    D --> F["STOMP"]
    E --> G["REST API"]
    P --> F
    P --> G
    F --> H["React + ApexCharts"]
    G --> H
```

## Data source

One combined WebSocket connection consumes the following streams per symbol:

- `<symbol>@trade`: price, quantity, trade ID, timestamp, and maker side;
- `<symbol>@ticker`: price, change, high, low, volume, bid, and ask over a
  rolling 24-hour window;
- `<symbol>@kline_1m`: partial and closed one-minute candles.

The server uses `/api/v3/klines` for startup and periodic reconciliation.
It sets the inclusive `endTime` to the final millisecond of the last complete
UTC minute before sending each request. This keeps the open candle out of the
history limit, even if the response arrives in the next minute. The browser
never calls Binance directly.

## Event flow

1. The Java WebSocket client receives a combined Binance envelope.
2. The mapper converts numbers to `BigDecimal`, timestamps to `Instant`, and
   rejects invalid required fields.
3. The pipeline preserves the upstream `sourceSequence`, maintains monotonic
   versions per topic, records `receivedAt`, and ignores late or duplicate
   events. A live Binance kline requires the last trade ID (`L`). Historical
   candles without an ID use `-1`, keeping timestamps out of the ID sequence.
   The opening minute takes precedence so an empty minute can follow a busy one.
4. Tickers and candles update memory and Redis. Publication to the interface is
   bounded and coalesced so a slow client cannot create an unbounded backlog.
5. A closed candle is persisted with an idempotent UPSERT. Its checkpoint is
   updated in the same transaction.
6. The final candle version is published only after the transaction commits.
   The REST history keeps the PostgreSQL close if Redis has an update
   for the same minute. A cached candle can extend the series only for the
   active provider, symbol and interval. When replaying buffered messages,
   the browser keeps a closed REST candle closed. Within the same minute and state it compares trade IDs and source
   timestamps before falling back to the topic sequence.
7. A forecast REST request calculates on demand. Independently, the scheduled
   publisher recalculates at `FORECAST_REFRESH_INTERVAL` and emits the result
   over STOMP.

## Storage responsibilities

| Layer | Responsibility | Not used for |
| --- | --- | --- |
| Memory | Latest state and local degradation fallback | Durability |
| Redis | Snapshots, current candle, and TTLs | Source of truth |
| PostgreSQL | Closed candles and checkpoints | Persisting every tick |

The active profile selects the Redis namespace before the first feed event.
The in-memory cache and Redis reader check the provider and symbol, plus the
interval for candles, so a restart in demo mode cannot reuse live prices.

An expired Redis key means the data is unavailable; it never means the price is
zero. If Redis fails, the live path uses local state and candles continue to be
persisted. If PostgreSQL fails, historical access is degraded. Once the
database recovers, periodic REST reconciliation idempotently reapplies the
configured window.

Forecasts are derived read models, not a durable market-data source of truth.
They can be recalculated from closed candles. A forecast that cannot meet its
history or freshness requirements reports an explicit non-ready state instead
of inventing a result.

## Consistent frontend bootstrap

To reduce the race window between REST and WebSocket:

1. React connects and subscribes to the topics;
2. it temporarily buffers incoming events;
3. it fetches the snapshot and history through REST;
4. it records the REST ticker version for each watchlist pair that loaded
   successfully. The other streams maintain separate version counters.
5. it discards duplicate or older versions within each stream. A pair that
   failed to load can rejoin the watchlist on its next ticker update.

The client caps both the candle history and the recent trade list.
Only a price, trade or candle update accepted for the selected pair refreshes
the client timer. Duplicate frames, telemetry and watchlist changes leave a
stale feed marked stale. In the browser simulator the counters update every
second. Its chart samples every ten seconds and keeps 361 points for an hour
of history, including both endpoints.

## Core contracts

REST:

- `GET /api/v1/markets`
- `GET /api/v1/markets/{symbol}/snapshot`
- `GET /api/v1/markets/{symbol}/candles?interval=1m&limit=500`
- `GET /api/v1/markets/{symbol}/kpis`
- `GET /api/v1/markets/{symbol}/forecast`
- `GET /api/v1/system/status`
- `GET /actuator/health`
- `GET /actuator/prometheus`

STOMP:

- native endpoint: `/ws`
- `/topic/market/{symbol}/snapshot`
- `/topic/market/{symbol}/candle`
- `/topic/market/{symbol}/trades`
- `/topic/market/{symbol}/kpis`
- `/topic/market/{symbol}/forecast`
- `/topic/system/status`

Every STOMP envelope includes `schemaVersion`, `type`, `version`, and
`emittedAt`. The `version` field orders updates within a topic. The `data`
payload depends on the event type. For example, a ticker includes
`sourceEventTime` and `updatedAt`, while a forecast has its own calculation
time and expiry.

The forecast response has one of five states: `READY`, `DISABLED`,
`INSUFFICIENT_DATA`, `STALE_DATA`, or `UNAVAILABLE`. `UNAVAILABLE` distinguishes
an operational calculation failure from a known data-quality or configuration
state. Disabling calculation does not hide state: REST and STOMP can carry a
`DISABLED` snapshot.

A `READY` response contains both 15- and 60-minute horizons in the same
snapshot. `generatedAt` records calculation time and `validUntil` tells clients
when the snapshot must no longer be treated as current. It is not a market or
accuracy guarantee. Forecast events use the `FORECAST` type and the same
versioned-envelope rules as the other market topics.

## Resilience

- reconnection with exponential backoff and jitter;
- preventive rotation before the upstream connection's 24-hour limit;
- per-symbol ordered processing without requiring a global order;
- deduplication by trade ID and candle key;
- periodic REST reconciliation; missing candles repaired in history are
  republished to connected clients;
- explicit forecast states and a naive-random-walk fallback when the EWMA
  candidate does not improve mean absolute error in the chronological model-
  selection segment;
- explicit `CONNECTING`, `LIVE`, `DEMO`, `RECONNECTING`, `STALE`, and
  `OFFLINE` states;
- Spring SimpleBroker for the single-instance MVP; multiple replicas require a
  broker relay such as RabbitMQ.

The readiness probe confirms that the HTTP process can serve requests; it does
not block the application because an external dependency is degraded. Redis
and the upstream source appear in the status contract, while persistence
failures place the pipeline in a degraded state. Nginx's `/healthz` endpoint
checks only static-file delivery.

## Security

- read-only system with no order-placement or trading route;
- no API key required for the public data used by the application;
- explicitly configured frontend origins;
- WebSocket transport limits for message size, send duration, and buffer size;
- public Actuator surface restricted to health, info, and Prometheus according
  to the environment;
- secrets and credentials supplied through environment variables.

## Future scaling

The first scaling step is to preserve the current contract while replacing the
simple STOMP broker with a relay. If raw-trade persistence becomes necessary,
it should use a durable queue and a retention policy rather than the MVP's
synchronous PostgreSQL path.

## Official references

- [Binance Spot WebSocket Streams](https://developers.binance.com/docs/binance-spot-api-docs/web-socket-streams)
- [Binance Spot REST Market Data](https://developers.binance.com/docs/binance-spot-api-docs/rest-api/market-data-endpoints)
- [Spring WebSocket/STOMP](https://docs.spring.io/spring-framework/reference/web/websocket/stomp.html)
- [Spring Boot 3.5 requirements](https://docs.spring.io/spring-boot/3.5/system-requirements.html)
