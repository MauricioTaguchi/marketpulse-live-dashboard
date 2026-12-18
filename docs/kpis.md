# KPI definitions

KPIs are grouped into **market context**, **analytical diagnostics**,
**experimental forecast diagnostics**, and **pipeline reliability**. No metric
is presented as a buy or sell recommendation.

## Market context

### Current price

The selected pair's latest ticker price, `c`. BTC/USDT is a Binance-specific
market, and USDT is not identical to USD.

### Rolling 24-hour return

\[
R_{24h}=100\left(\frac{c}{o}-1\right)
\]

Both `c` and `o` come from the same ticker snapshot. This is a rolling window,
not a UTC calendar day, and it excludes fees.

### Rolling 24-hour notional volume

The ticker's quote-asset volume field, `q`. For BTC/USDT, the unit is USDT. It
must not be aggregated with pairs that use a different quote asset.

### Best bid/ask spread

\[
Spread\%=100\frac{ask-bid}{(ask+bid)/2}
\]

The metric is unavailable when `bid <= 0`, `ask <= 0`, or `ask < bid`.

## Analytical metrics

### One-hour realized volatility

Given 61 consecutive one-minute candle closes:

\[
r_i=\ln\left(\frac{C_i}{C_{i-1}}\right)
\]

\[
RV_{1h}=100\sqrt{\sum_{i=1}^{60}r_i^2}
\]

The 61 closes must end at the last completed UTC minute. After a feed delay,
`volatilityAsOf` identifies the latest available close and
`volatilityCoverageComplete` stays false until every return in the current
window is available. The panel then shows the realized value without
annualizing it.

### Five-minute aggressor-flow imbalance

For each trade, `p_i` is the price, `q_i` is the quantity, and `m_i` is
Binance's `isBuyerMaker` flag:

\[
B=\sum_{m_i=false}p_iq_i
\]

\[
S=\sum_{m_i=true}p_iq_i
\]

\[
AFI_{5m}=100\frac{B-S}{B+S}
\]

The result ranges from -100% to +100% and is unavailable when `B+S=0`. It
must always be accompanied by the `B+S` notional and trade count. This metric
describes the aggressor side of executed trades, not the order book or
causality.

The service retains at most 50,000 individual trades per pair. If it must
evict a trade before the five-minute window ends, `tradeWindowTruncated`
becomes true. The API returns null for `tradeCount5m`, `aggressionNotional5m`,
`aggressionImbalance5mPercent` and `vwap5m`. The dashboard shows a warning
until the last discarded trade falls outside the window. This flag reports
local capacity loss only. It cannot detect upstream gaps.

## Experimental forecast diagnostics

The 15- and 60-minute projections are statistical diagnostics, not trading
signals. They use consecutive closed one-minute candles and are reported only
when the configured history and freshness checks pass. Full methodology and
configuration are documented in [forecasting.md](forecasting.md).

### Point forecast and interval

The candidate model applies exponentially weighted estimation to one-minute
log returns. Walk-forward origins are split chronologically into initial model
selection, intermediate calibration, and a later final holdout. The first
segment compares EWMA with a naive random walk whose raw point forecast is the
latest observed close. EWMA is selected only when it reduces mean absolute
error; otherwise, the response names `NAIVE_RANDOM_WALK` as its fallback model.

Calibration residuals provide `q50` for the point adjustment and `q10`/`q90`
for a nominal empirical 80% interval. The final holdout evaluates the calibrated
point (`raw + q50`) and interval (`raw + q10` through `raw + q90`). After those
metrics are fixed, the current forecast recalibrates on all eligible historical
walk-forward residuals, including the former holdout observations. `80%`
describes a calibration target, not a guarantee that the future price will
remain inside the range.

### Direction probabilities

The direction classes use a minimum move around the latest close:

- 15 minutes: `UP` above +0.10%, `DOWN` below -0.10%, otherwise `STABLE`;
- 60 minutes: `UP` above +0.20%, `DOWN` below -0.20%, otherwise `STABLE`.

Each historical residual is added to the current raw forecast to form a
scenario, which is classified with the applicable band. Laplace smoothing adds
one count to each class before normalization, and the highest-probability class
becomes the label. The probabilities sum to 100%, subject to display rounding.
They are conditional scenarios around the current raw estimate, not calibrated
odds for all future market conditions.

### Walk-forward metrics

For each origin $i$ in the final chronological holdout, only earlier selection
and calibration observations are used. If $A_i$ is the later observed close and
$F_i$ is the calibrated point forecast:

\[
MAE\%=\frac{100}{n}\sum_{i=1}^{n}\left|\frac{F_i-A_i}{A_i}\right|
\]

\[
RMSE\%=100\sqrt{\frac{1}{n}\sum_{i=1}^{n}\left(\frac{F_i-A_i}{A_i}\right)^2}
\]

Directional accuracy is the percentage of origins for which the
highest-probability label and observed direction class match. Interval coverage
is the percentage of observed closes between the calibrated `q10` and `q90`
bounds. Every metric is accompanied by its holdout sample count; a small sample
must not be treated as strong evidence.

## Pipeline health

### Throughput

Events received by the backend per second over a rolling ten-second window,
before deduplication and browser-update coalescing. This is neither the STOMP
publication rate nor a maximum-capacity benchmark.

### Latest-event age by stream

\[
Freshness_s=nowUTC-\max(sourceEventTime_s)
\]

Freshness is calculated separately for trade, ticker, and candle streams so an
active stream cannot mask a stalled one.

### Ingestion p95 latency

\[
LatencyP95_{5m}=Q_{0.95}(receivedAt_i-sourceEventTime_i)
\]

The server combines latency histograms for the current second and the
preceding 299 seconds. Every arrival contributes to the nearest-rank p95.
The histogram stores exact milliseconds through 4,095 ms. Larger values use
128 bins per doubling and report the lower edge, with less than 0.8% rounding
error. Clock skew can affect the result. The measurement ends on arrival at
the backend, before STOMP delivery and browser rendering.

### One-hour candle coverage

\[
Coverage_{1h}=100\frac{minutes\ with\ a\ distinct\ closed\ candle}{60}
\]

System coverage counts the distinct completed minutes for each configured
symbol and divides their sum by 60 times the number of symbols. A pair without
any closed candles in the last hour contributes zero out of 60, including
during startup. A missing candle is never filled silently. Realized volatility
requires 61 consecutive closes to produce 60 returns and remains in the `insufficient data`
state until that window is complete.

### Trade-gap rate

For individual trades:

\[
Expected=\max(id)-\min(id)+1
\]

\[
GapRate=100\frac{Expected-count(distinct\ id)}{Expected}
\]

The window resets or is reconciled after a symbol change or reconnection.

### Duplicates and reconciliation

- `duplicateRate`: duplicate IDs divided by events received in the window;
- `candleVolumeError`: percentage difference between locally aggregated volume
  and the official volume for the same closed candle when the denominator is
  greater than zero;
- `reconnects24h`: upstream reconnections observed over the last 24 hours.

In the executable MVP, throughput, freshness, ingestion p95 latency, candle
coverage, and reconnections are emitted through `/api/v1/system/status` and the
status topic. Prometheus also exposes the total duplicate count. Windowed gap
rate, windowed duplicate rate, and volume-reconciliation error remain documented
as future instrumentation; the interface displays `Unavailable` instead of
inventing values.

## Targets and status thresholds

The project does not establish definitive green, yellow, and red thresholds
without an observed baseline. As an initial operating rule, a ticker or candle
is marked stale after exceeding three times its expected cadence. Trades rely
on connection state and heartbeat because they have no fixed periodicity.
