# KPI definitions

KPIs are grouped into **market context**, **analytical diagnostics**, and
**pipeline reliability**. No metric is presented as a buy or sell
recommendation.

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

The metric is calculated only when all 60 returns are covered. It is
backward-looking, not annualized, and not treated as a forecast.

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

This metric uses valid events received over the rolling five-minute window. It
covers source, network, and backend arrival time; it excludes STOMP delivery and
rendering. Because clocks can differ, the infrastructure should keep the server
clock synchronized and interpret the result with care.

### One-hour candle coverage

\[
Coverage_{1h}=100\frac{minutes\ with\ a\ distinct\ closed\ candle}{60}
\]

Coverage is calculated per observed symbol and aggregated into system status. A
missing candle is never filled silently. Realized volatility requires 61
consecutive closes to produce 60 returns and remains in the `insufficient data`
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

