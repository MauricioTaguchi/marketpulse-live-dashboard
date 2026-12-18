# MarketPulse

When the price on a chart stops moving, how do you tell whether the market went quiet or the feed stopped updating?

I built MarketPulse to check both from the same dashboard. **Overview** shows one-minute candles, recent trades and a watchlist for BTC/USDT, ETH/USDT and SOL/USDT. **Pipeline** shows when each stream last received an event. If trades keep arriving while the ticker falls behind, I can spot the gap even when the connection still looks healthy.

[Watch the 12-minute simulated replay](https://mauriciotaguchi.com.br/demos/marketpulse/?lang=en) · [Architecture and API](docs/architecture.md) · [Metric definitions](docs/kpis.md)

![MarketPulse Overview with simulated market data](docs/design/marketpulse-overview-desktop.png)

## Run the dashboard

### With the Java service

For a **new local installation**, run these commands from the project root with Docker Compose v2, Make and OpenSSL. The demo uses a simulated feed through the same REST and WebSocket interfaces as the live profile.

```bash
make init
docker compose config --quiet
SPRING_PROFILES_ACTIVE=demo docker compose up --build --wait
```

Run `make init` once. It creates a private, Git-ignored `.env` with a random PostgreSQL user, password and Compose project name. The project name keeps the new volumes separate. The command refuses to overwrite an existing file. Keep it private and use `docker compose config --quiet` for validation to avoid printing resolved values.

**Existing installation.** Skip `make init`. Keep the original project name and volumes. Set `DATABASE_USERNAME` and `DATABASE_PASSWORD` to their existing values through your local environment or secret manager. Changing these settings does not rotate the password of an initialized PostgreSQL volume. Check that neither variable is overridden in the shell. Set both forecast history settings to at least 300 if your local overrides are older. When running the JAR directly, supply both database variables in the process environment.

Open [the dashboard](http://localhost:3000) and check the source above the metrics. To inspect what the server sends, open the [BTC/USDT snapshot](http://localhost:8080/api/v1/markets/BTCUSDT/snapshot) and [pipeline status](http://localhost:8080/api/v1/system/status).

Select **Pipeline** and change the chart from **15m** to **1h**. The chart shows the history collected so far. Changing the time range leaves the calculation windows intact. Throughput counts incoming events over ten seconds. The p95 latency measures the delay from the source timestamp to arrival at the server over the last five minutes. Browser rendering adds time beyond that measurement.

To use **public Binance Spot data**, run the following command. The generated configuration defaults to `demo`. The command below overrides that setting for this run. Availability depends on network access to Binance. No API key is required.

```bash
SPRING_PROFILES_ACTIVE=live docker compose up --build --wait
```

Stop the stack with `docker compose down`. This keeps the database and Redis volumes. The defaults in [`.env.example`](.env.example) are for local development. If you change the frontend port, add its origin to `CORS_ALLOWED_ORIGINS`.

### In the browser only

With Node.js 24 and npm, start the React client from the repository root.

```bash
cd frontend
npm ci
VITE_FORCE_DEMO=true npm run dev
```

Open [localhost:5173](http://localhost:5173). The local simulator supplies the prices, forecasts and telemetry without contacting the backend. In PowerShell, set `$env:VITE_FORCE_DEMO = "true"` before running `npm run dev`.

In a normal build, **Use local demo** switches only the current tab to simulated data. **Connect to server** requests a fresh snapshot. If the initial request fails, the client labels the simulation and retries. If an established stream drops, treat the displayed prices as last known values until it reconnects.

## How updates reach the chart

The Spring Boot service reads trades, tickers and one-minute candles. Redis holds recent snapshots and the open candle. PostgreSQL stores a closed candle and its checkpoint in one transaction. The service publishes the final candle after that transaction commits. Recent trades stay in a bounded memory buffer. [Storage decisions](docs/adr/0002-storage-boundaries.md)

One race I had to handle was an update arriving over WebSocket while React was still waiting for the REST snapshot. The client subscribes first and buffers updates. It then checks versions independently for each stream and watchlist pair.

For example, if the ETH snapshot is already at version 12, a queued ETH update at version 11 would roll the price back. The client drops it and accepts version 13, even if the selected BTC ticker is already at version 300. The [client tests](frontend/src/services/api.test.ts) cover that ordering and recovery when a watchlist request fails.

## Scope and limits

- The dashboard is read-only. Prices and 24-hour quote volume are in USDT. Only one-minute market candles are available.
- The [experimental forecasts](docs/forecasting.md) use closed candles to estimate prices 15 and 60 minutes ahead. By default, they need at least 300 consecutive candles and report stale data after three minutes. Set `FORECAST_ENABLED=false` to turn off server forecasts.
- The 80% interval is an empirical target. Future coverage can differ from the historical results. This project is for studying market data and offers no investment advice.
- If a five-minute window exceeds 50,000 trades, the dashboard hides the partial totals until coverage recovers. The volatility panel shows the latest closing time in UTC.
- The built-in STOMP broker runs on a single application instance. See [API endpoints and topics](docs/architecture.md#core-contracts) for the integration details.

## Tests and build

Run these checks from the repository root with JDK 17, Maven 3.9 and Node.js 24.

```bash
(cd backend && mvn verify)
(cd frontend && npm ci && npm test && npm run build)
```

[Design notes](docs/design-system.md) · [MIT license](LICENSE)
