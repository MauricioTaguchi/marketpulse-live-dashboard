# Experimental statistical forecasting

The service estimates the price 15 and 60 minutes after the last closed
one-minute candle. It tests whether weighting recent returns more heavily
improves on a simple baseline of carrying the last close forward. Each
horizon is evaluated separately, so the models can differ.

The estimates are experimental and should never be used as investment advice.

## Output

A `READY` snapshot contains both forecast horizons and identifies the model
selected for each one. Each horizon reports:

- a point estimate and target timestamp;
- expected percentage return from the latest observed close;
- lower and upper bounds for a nominal empirical 80% interval;
- smoothed empirical probabilities for `UP`, `STABLE`, and `DOWN`;
- walk-forward sample count, MAE, RMSE, directional accuracy, and interval
  coverage.

Every snapshot includes `generatedAt` and `validUntil`. Clients should stop
treating a snapshot as current after `validUntil`; this timestamp is an
operational freshness boundary, not a promise that the projected price remains
accurate until then. For `READY`, it is the latest eligible candle close plus
`FORECAST_MAX_DATA_AGE`. Non-ready snapshots can expire immediately at
`generatedAt`.

Snapshots are available through:

- REST: `GET /api/v1/markets/{symbol}/forecast`, calculated on demand;
- STOMP: `/topic/market/{symbol}/forecast` with envelope type `FORECAST`,
  recalculated and published on the configured refresh cadence.

For example:

```bash
curl http://localhost:8080/api/v1/markets/BTCUSDT/forecast
```

## Data gates

The engine uses only closed, consecutive, positive-price `1m` candles sorted by
open time. Partial candles are excluded. It requires at least
`FORECAST_MINIMUM_HISTORY` valid observations from a window capped by
`FORECAST_HISTORY_LIMIT`. The age of the newest eligible candle must not exceed
`FORECAST_MAX_DATA_AGE`.

These gates prevent a point estimate from being presented when the evidence is
missing, out of order, gapped, or stale. The response reports one of the
following states:

| Status | Meaning |
| --- | --- |
| `READY` | Both horizons passed data checks and were calculated. |
| `DISABLED` | Forecasting was turned off by configuration. |
| `INSUFFICIENT_DATA` | Too few consecutive closed candles are available. |
| `STALE_DATA` | The most recent eligible candle is too old. |
| `UNAVAILABLE` | An operational failure prevented a forecast from being produced. |

Disabling the feature skips statistical calculation, but REST responses and
STOMP updates may still carry `DISABLED` so clients can distinguish configuration
from missing data or an operational failure.

## Candidate and baseline

For consecutive closes $C_t$, the engine works in log-return space:

\[
r_t=\ln\left(\frac{C_t}{C_{t-1}}\right)
\]

`EWMA_LOG_RETURN` is the candidate model. It gives more influence to recent
returns while retaining a bounded historical window. The benchmark is
`NAIVE_RANDOM_WALK`, which assumes the best point estimate for the horizon is
the latest known close.

The candidate first winsorizes extreme one-minute returns around their median
using a median-absolute-deviation guardrail, then applies EWMA. Its estimated
drift is shrunk by 50%, and the raw horizon log return is capped at ±3% for 15
minutes and ±6% for 60 minutes. These bounds reduce numerical and outlier-driven
instability; they do not make the forecast safe or certain.

Model evaluation is walk-forward: at each historical origin, training uses only
data that would have been available at that time, and the prediction is compared
with the close observed 15 or 60 minutes later. This avoids look-ahead leakage.

Eligible origins are split chronologically into three non-overlapping stages:

1. **Initial selection:** compare raw EWMA and random-walk point forecasts. EWMA
   is retained only when it has lower mean absolute error; otherwise the horizon
   falls back to `NAIVE_RANDOM_WALK`.
2. **Intermediate calibration:** collect residuals for the selected model and
   estimate their median (`q50`), lower quantile (`q10`), upper quantile (`q90`),
   and direction-scenario frequencies.
3. **Final holdout:** evaluate the already selected and calibrated forecast on
   later, untouched origins.

Each split skips a full forecast horizon between stages. At the minimum
history of 300 closes, the one-hour backtest uses the following zero-based
indices. The final outcome in each stage arrives one minute before the first
forecast in the next stage.

| Stage | Forecast origins | Observed targets |
| --- | --- | --- |
| Selection | 60–79 | 120–139 |
| Calibration | 140–159 | 200–219 |
| Holdout | 220–239 | 280–299 |

For the 15-minute forecast the gaps are 15 minutes each. Model selection
runs separately for each horizon. Forecasts within a stage overlap in time,
so the sample count does not imply independent observations.

## Empirical uncertainty

For a raw selected-model log-return forecast, the calibrated point is
`raw + q50`; the interval is `raw + q10` through `raw + q90`. The final holdout
metrics evaluate exactly those calibrated values, rather than evaluating the raw
model and presenting a different production forecast.

After holdout evaluation is complete, the current operational forecast
recalibrates its residual quantiles using the complete eligible walk-forward
history. At that point the former holdout outcomes are historical observations;
their use improves the current estimate without changing the already recorded
holdout metrics. The 10th and 90th residual percentiles yield a **nominal
empirical 80% interval**.

The interval is not a promise of 80% future coverage. It assumes that the
calibration sample is informative about the next period; abrupt regime changes,
liquidity shocks, and external events can invalidate that assumption.

## Direction probabilities

MarketPulse applies a neutral band to avoid classifying immaterial changes as
directional moves:

| Horizon | `DOWN` | `STABLE` | `UP` |
| --- | --- | --- | --- |
| 15 minutes | return below -0.10% | return from -0.10% to +0.10% | return above +0.10% |
| 60 minutes | return below -0.20% | return from -0.20% to +0.20% | return above +0.20% |

For every historical residual, the engine creates a scenario equal to the
current raw model forecast plus that residual and classifies the scenario with
the applicable neutral band. `UP`, `STABLE`, and `DOWN` counts then receive
Laplace smoothing by adding one observation to every class before normalization.
The label is the class with the highest resulting probability.

The probabilities therefore describe scenarios anchored to the **current raw
forecast**, not only unconditional historical direction counts. They sum to
100%, apart from display rounding, but are not universal or guaranteed odds.

## Backtest interpretation

The response exposes evidence rather than hiding model quality:

- **samples**: evaluated origins in the final chronological holdout;
- **MAE**: mean absolute relative price error;
- **RMSE**: root-mean-square relative price error, which penalizes large misses;
- **directional accuracy**: share for which the highest-probability holdout
  label matches the realized `UP`, `STABLE`, or `DOWN` class;
- **interval coverage**: share of holdout prices inside the calibrated `q10` to
  `q90` bounds.

The holdout is later than the selection and calibration segments, but it remains
a limited slice of the configured recent-history window, not an independent
long-term performance study. Metrics evaluate the calibrated point
(`raw + q50`), probabilistic label, and interval actually presented by the
method. They do not include trading fees, spread, slippage, or execution
constraints.

## Configuration

Docker Compose forwards these environment variables to Spring Boot:

| Variable | Default | Purpose |
| --- | --- | --- |
| `FORECAST_ENABLED` | `true` | Enables calculation; when false, REST/STOMP may report `DISABLED`. |
| `FORECAST_HISTORY_LIMIT` | `500` | Maximum number of recent closed candles loaded. |
| `FORECAST_MINIMUM_HISTORY` | `300` | Minimum valid history required before forecasting. |
| `FORECAST_REFRESH_INTERVAL` | `15s` | STOMP recalculation and publication cadence. |
| `FORECAST_MAX_DATA_AGE` | `3m` | Maximum age of the newest closed candle before `STALE_DATA`. |

Both history values must be between 300 and 1,000. The limit must be at
least the configured minimum. Update older settings below 300 before starting
the service. The one-hour model needs 60 initial returns, three blocks of 20
origins, two gaps of 60 and a final 60 minutes to observe the last target.
Shorter histories return `INSUFFICIENT_DATA` without backtest metrics.
Duration settings accept positive values such as `15s` and `3m`.
`FORECAST_MAX_DATA_AGE` controls input freshness independently of the forecast
horizon.

Follow the [local setup](../README.md#with-the-java-service) to configure the
two required database variables. Keep any existing project name and credentials.
After updating the forecast settings, validate the file before restarting.

```bash
docker compose config --quiet
SPRING_PROFILES_ACTIVE=demo docker compose up --build -d
```

To disable forecasting for one Git Bash invocation:

```bash
FORECAST_ENABLED=false docker compose up --build -d
```

Re-enable it with:

```bash
FORECAST_ENABLED=true docker compose up --build -d
```

## Live and demo modes

In `live` mode, the history comes from public Binance Spot data; no API key is
required. Availability and cadence still depend on Binance and the network.

In `demo` mode, deterministic synthetic history makes the full pipeline
reproducible without an external provider:

```bash
SPRING_PROFILES_ACTIVE=demo docker compose up --build -d
```

Demo mode validates calculation, transport, rendering, and failure states. Its
synthetic outcomes do **not** validate predictive accuracy on a real market.

## Limitations and responsible use

- Inputs are limited to recent close-price history; the model has no news,
  macroeconomic data, order-book depth, funding, derivatives, or on-chain data.
- Historical relationships can change suddenly, especially in cryptocurrency
  markets. A low recent error does not imply similar future performance.
- The empirical interval can be too narrow during volatility shocks.
- Probabilities are sample summaries, not guarantees or personalized advice.
- The system is read-only and does not place or simulate orders.

Use the forecast as an engineering demonstration and exploratory statistic.
Verify market information independently and never base a financial decision on
this output alone.
