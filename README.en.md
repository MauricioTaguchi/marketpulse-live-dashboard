# MarketPulse

A **near-real-time**, event-driven cryptocurrency and data-pipeline observability dashboard built with Java, Spring Boot, React, PostgreSQL, and Redis.

[Architecture](docs/architecture.md) · [KPI definitions](docs/kpis.md) · [Design system](docs/design-system.md)

MarketPulse consumes public Binance Spot data, normalizes and processes events in the backend, keeps recent state in memory and Redis, persists closed candles in PostgreSQL, and streams updates to the interface over WebSocket/STOMP. The project demonstrates an end-to-end pipeline — from source to chart — with market, data-quality, and operational-health metrics.

> **Near-real-time, not hard real-time:** latency depends on the source, network, processing, and rendering. The system measures it instead of promising a fixed duration.

![MarketPulse overview dashboard](docs/design/marketpulse-overview-desktop.png)

> This is an **actual application screenshot** captured in deterministic `demo` mode, so its displayed values are simulated. In `live` mode, the same interface uses public Binance data.

## Key features

- Continuous ingestion of Binance Spot trades, rolling 24-hour ticker data, and one-minute candles.
- Historical bootstrap and periodic reconciliation of recent candles through the source REST API.
- Safe normalization with `BigDecimal`, UTC timestamps with `Instant`, per-topic monotonic versions, and deduplication.
- Dashboard updates over WebSocket/STOMP, with no periodic browser polling.
- Candlestick and volume charts, watchlist, recent trades, and explicit connection states.
- Pipeline view with throughput, ingestion p95 latency, per-stream freshness, coverage, and reconnections; advanced quality metrics are explicitly unavailable when evidence is insufficient.
- Redis for snapshots and the current candle; PostgreSQL for closed candles and checkpoints.
- Idempotent UPSERT and final-candle publication only after a successful commit.
- Reconnection with backoff and jitter, periodic REST reconciliation, and explicit degraded states.
- Health checks and operational metrics through Spring Boot Actuator and Prometheus.
- Responsive dark interface with `prefers-reduced-motion` support.
- `live` and `demo` modes, so the project can be presented without relying on external API availability.

## Architecture

```mermaid
flowchart TD
    A["Binance WebSocket"] --> B["Java ingestion and normalization"]
    R["Binance REST"] --> B
    B --> C["Redis: hot state"]
    B --> D["PostgreSQL: candles and checkpoints"]
    C --> E["WebSocket / STOMP"]
    D --> F["REST API"]
    E --> G["React + ApexCharts"]
    F --> G
```

The browser never calls Binance directly. The backend centralizes event validation, ordering, deduplication, storage, and distribution.

### Data flow

1. The backend receives events from Binance public streams.
2. Each event is validated, normalized, and keeps its upstream order; every published topic receives a monotonic version.
3. The snapshot and current candle update memory and Redis with TTLs.
4. Closed candles are persisted idempotently in PostgreSQL.
5. REST provides initial state and history; STOMP sends subsequent updates.
6. The frontend combines both sources without replaying old events and updates only the affected components.

See [docs/architecture.md](docs/architecture.md) for details about resilience, consistency, and scaling.

## Stack

| Layer | Technologies |
| --- | --- |
| Backend | Java 17, Spring Boot 3.5, Spring Web, WebSocket/STOMP, JDBC, Validation |
| Data | PostgreSQL, Redis, Flyway |
| Frontend | React 19, TypeScript, Vite, ApexCharts, Tailwind CSS, STOMP.js |
| Observability | Spring Boot Actuator, Micrometer, Prometheus |
| Testing | JUnit/Spring Boot Test, Vitest, Testing Library |
| Local infrastructure | Docker Compose, Nginx |

## Quick start with Docker Compose

### Prerequisites

- Docker with the Docker Compose plugin

After downloading and extracting the project:

```bash
cd marketpulse-live-dashboard
```

### Live mode

Start the application with public Binance data. No API key is required:

```bash
docker compose up --build
```

Open [http://localhost:3000](http://localhost:3000). The backend is available at `http://localhost:8080`.

The `marketpulse` credentials in `.env.example` are for local development only. When changing `FRONTEND_PORT`, include the new origin in `CORS_ALLOWED_ORIGINS`.

### Demo mode

Start the same application with a deterministic local source, suitable for development and demonstrations that do not depend on Binance at runtime:

```bash
SPRING_PROFILES_ACTIVE=demo docker compose up --build
```

On PowerShell:

```powershell
$env:SPRING_PROFILES_ACTIVE = "demo"
docker compose up --build
```

Demo-mode values are simulated and do not represent market quotes.

To stop the services, press `Ctrl+C`, then run:

```bash
docker compose down
```

## Manual setup

In addition to Java 17, Maven, and Node.js 24/npm, keep PostgreSQL and Redis instances available and configure the backend credentials through environment variables.

### Backend

```bash
cd backend
mvn spring-boot:run
```

The service starts at [http://localhost:8080](http://localhost:8080) by default. Set `SPRING_PROFILES_ACTIVE=demo` before the command to use the demonstration source.

### Frontend

In another terminal:

```bash
cd frontend
cp .env.example .env
npm ci
npm run dev
```

Open [http://localhost:5173](http://localhost:5173). To force only the interface's local simulation, set `VITE_FORCE_DEMO=true` in `.env`.

## Application contracts

### REST

| Method | Endpoint | Purpose |
| --- | --- | --- |
| `GET` | `/api/v1/markets` | Monitored markets |
| `GET` | `/api/v1/markets/{symbol}/snapshot` | Current snapshot and reference version |
| `GET` | `/api/v1/markets/{symbol}/candles?interval=1m&limit=500` | Closed history plus the current candle, when available |
| `GET` | `/api/v1/markets/{symbol}/kpis` | Analytical KPIs for the selected market |
| `GET` | `/api/v1/system/status` | Stream and dependency status |
| `GET` | `/actuator/health` | Application health check |
| `GET` | `/actuator/prometheus` | Prometheus-format metrics |

### WebSocket/STOMP

Connect to `/ws` and subscribe to the required topics:

| Topic | Payload |
| --- | --- |
| `/topic/market/{symbol}/snapshot` | Price, ticker, and consolidated snapshot |
| `/topic/market/{symbol}/candle` | Partial or closed one-minute candle |
| `/topic/market/{symbol}/trades` | Recent trades |
| `/topic/market/{symbol}/kpis` | Updated KPIs |
| `/topic/system/status` | Connection, freshness, and dependencies |

STOMP envelopes carry `schemaVersion`, `type`, `version`, and `emittedAt`. Market events also include `symbol`, `sourceEventTime`, and `receivedAt` inside `data`. The `version` field orders each topic; `sourceSequence` inside an event identifies upstream order.

## KPIs

| Category | Indicators |
| --- | --- |
| Market | current price, rolling 24h return, rolling 24h notional volume, and best bid/ask spread |
| Analytics | one-hour realized volatility and five-minute aggressor-flow imbalance |
| Pipeline | throughput, per-stream freshness, ingestion p95 latency, and reconnections |
| Quality | candle coverage; gap rate, duplicate rate, and volume reconciliation documented for future instrumentation |

One-hour volatility is calculated only from 60 valid returns with complete coverage. Aggressor-flow imbalance describes executed trades, not the order book. Formulas, units, and unavailable-data cases are documented in [docs/kpis.md](docs/kpis.md).

## Tests and checks

Backend:

```bash
cd backend
mvn test
```

Frontend:

```bash
cd frontend
npm test
npm run typecheck
npm run build
```

Tests should cover deterministic domain rules, KPI calculations, idempotency, REST/STOMP contracts, and critical interface states. The commands above validate the project locally; this README does not present performance figures without a reproducible measurement.

## Project structure

```text
marketpulse-live-dashboard/
├── backend/                 # Spring Boot, ingestion, domain, APIs, and persistence
├── frontend/                # React, charts, and Overview/Pipeline views
├── docs/
│   ├── architecture.md      # Flow, consistency, resilience, and security
│   ├── kpis.md              # Indicator definitions and formulas
│   ├── design-system.md     # Visual and responsive rules
│   └── design/              # Application screenshots
├── docker-compose.yml       # Local orchestration
├── README.md                # Canonical project documentation
└── README.en.md             # English compatibility copy
```

## Technical decisions

- **WebSocket/STOMP instead of polling:** avoids repeated requests and lets the server publish only when something changes.
- **Redis is not the source of truth:** it accelerates recent state; durable closed candles and checkpoints live in PostgreSQL.
- **No persistence for every tick:** the MVP keeps ephemeral trades in bounded buffers and persists closed candles, avoiding excessive synchronous writes.
- **Consistency before publication:** a final candle is broadcast only after its transaction commits, using an idempotent UPSERT.
- **Per-symbol ordering:** monotonic sequences and deduplication avoid requiring a global order and simplify reconciliation.
- **REST + STOMP bootstrap:** the frontend subscribes first, buffers messages, loads the snapshot/history, and applies only later sequences.
- **Bounded update pressure:** backend coalescing and frontend ring buffers prevent unbounded queue growth.
- **Explicit precision and time:** financial values use `BigDecimal`; timestamps use UTC `Instant` values.
- **Simple broker for the MVP:** Spring's SimpleBroker supports one instance; multiple replicas require a broker relay such as RabbitMQ.

## Known limitations

- Live-mode availability and cadence depend on Binance, the network, and source limits.
- The project provides near-real-time behavior and does not guarantee fixed latency or hard real-time processing.
- `BTC/USDT` is a specific Binance market; USDT should not be treated as USD without qualification.
- The application uses public data, is read-only, and cannot place orders.
- Aggressor-flow imbalance does not represent order-book depth or predict price direction.
- The simple STOMP broker is appropriate for a single-instance MVP, not a cluster without additional infrastructure.
- Live candles are ingested and stored at `1m`; the market view's `5m`, `15m`, and `1h` controls remain disabled until backend aggregation is implemented. Pipeline time windows remain available.
- This MVP's frontend selector and watchlist model `BTCUSDT`, `ETHUSDT`, and `SOLUSDT`; when changing backend `MARKET_SYMBOLS`, also update `frontend/src/types/market.ts` and demo metadata.
- Demo mode supports development and presentation; its values are not real financial data.
- This repository does not claim a public deployment URL or capacity benchmark.

## Disclaimer

This is an educational and portfolio project. Its data, charts, and indicators are not investment advice, an offer, or a buy/sell signal. Cryptocurrency markets involve risk; financial decisions should rely on official sources and independent assessment.

Contributions are welcome through issues and pull requests.

Released under the [MIT License](LICENSE).
