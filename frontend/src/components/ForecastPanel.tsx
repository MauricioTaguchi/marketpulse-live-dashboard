import { memo, useEffect, useMemo, useState, type CSSProperties } from "react";
import { formatDecimal, formatInteger, formatPrice, formatTime } from "../lib/format";
import type {
  ConnectionState,
  ForecastDirection,
  ForecastHorizonMinutes,
  ForecastPoint,
  ForecastSnapshot,
  MarketSymbol,
} from "../types/market";
import { Panel } from "./Panel";

const FALLBACK_DISCLAIMER = "Experimental statistical projection based on historical market data. It may be wrong and is not financial advice.";

const HORIZONS: ReadonlyArray<{ value: ForecastHorizonMinutes; label: string; accessibleLabel: string }> = [
  { value: 15, label: "15 min", accessibleLabel: "15 minutes" },
  { value: 60, label: "1 hour", accessibleLabel: "1 hour" },
];

const STATUS_COPY: Record<Exclude<ForecastSnapshot["status"], "READY">, { title: string; fallback: string }> = {
  DISABLED: {
    title: "Forecasting is disabled",
    fallback: "Enable forecasting in the backend configuration to calculate projections.",
  },
  INSUFFICIENT_DATA: {
    title: "Building market history",
    fallback: "More consecutive closed one-minute candles are required before a forecast can be calculated.",
  },
  STALE_DATA: {
    title: "Market data is stale",
    fallback: "The latest candle is too old to produce a responsible projection.",
  },
  UNAVAILABLE: {
    title: "Forecast unavailable",
    fallback: "The forecasting service cannot produce a projection right now.",
  },
};

function directionCopy(direction: ForecastDirection): string {
  if (direction === "UP") return "Likely rise";
  if (direction === "DOWN") return "Likely fall";
  return "Likely stable";
}

function directionClass(direction: ForecastDirection): string {
  if (direction === "UP") return "positive";
  if (direction === "DOWN") return "negative";
  return "forecast-neutral";
}

function modelCopy(point: ForecastPoint): string {
  if (point.selectedModel === "EWMA_LOG_RETURN") return "EWMA log-return";
  if (point.selectedModel === "NAIVE_RANDOM_WALK") return "Naive random walk";
  return "Demo scenario";
}

function percentage(value: number, signed = false): string {
  const sign = signed && value > 0 ? "+" : "";
  return `${sign}${formatDecimal(value, 2)}%`;
}

function markerPosition(value: number, lower: number, upper: number): string {
  if (!Number.isFinite(value) || upper <= lower) return "50%";
  const position = Math.max(0, Math.min(100, ((value - lower) / (upper - lower)) * 100));
  return `${position}%`;
}

function ProbabilityRow({ label, value, tone }: { label: string; value: number; tone: string }) {
  const width = `${Math.max(0, Math.min(100, value))}%`;
  return (
    <div className="forecast-probability">
      <div className="forecast-probability__label">
        <span>{label}</span>
        <strong>{percentage(value)}</strong>
      </div>
      <div className="forecast-probability__track" aria-hidden="true">
        <span className={`forecast-probability__fill forecast-probability__fill--${tone}`} style={{ width }} />
      </div>
    </div>
  );
}

function ForecastStatusMessage({ forecast, expired = false }: { forecast: ForecastSnapshot | null; expired?: boolean }) {
  if (!forecast) {
    return (
      <div className="forecast-status" role="status">
        <strong>Forecast unavailable</strong>
        <p>The backend did not return a forecast for this market.</p>
      </div>
    );
  }
  if (forecast.status === "READY" && expired) {
    return (
      <div className="forecast-status forecast-status--stale_data" role="status" aria-live="polite" aria-atomic="true">
        <strong>Forecast expired</strong>
        <p>This projection is no longer valid. Waiting for a fresh forecast from the backend.</p>
        {forecast.validUntil ? <span>Valid until {formatTime(forecast.validUntil)} UTC</span> : null}
      </div>
    );
  }
  if (forecast.status === "READY") return null;
  const copy = STATUS_COPY[forecast.status];
  return (
    <div className={`forecast-status forecast-status--${forecast.status.toLowerCase()}`} role="status">
      <strong>{copy.title}</strong>
      <p>{forecast.statusMessage || copy.fallback}</p>
      {forecast.status === "INSUFFICIENT_DATA" ? (
        <span>
          {formatInteger(forecast.dataQuality.consecutiveCandles)} consecutive closed candles available
        </span>
      ) : null}
      {forecast.status === "STALE_DATA" ? (
        <span>Latest candle age: {formatDecimal(forecast.dataQuality.latestCandleAgeSeconds, 0)} seconds</span>
      ) : null}
    </div>
  );
}

export const ForecastPanel = memo(function ForecastPanel({
  forecast,
  symbol,
  connection,
}: {
  forecast: ForecastSnapshot | null;
  symbol: MarketSymbol;
  connection: ConnectionState;
}) {
  const [horizon, setHorizon] = useState<ForecastHorizonMinutes>(15);
  const [clockNow, setClockNow] = useState(() => Date.now());
  useEffect(() => {
    setClockNow(Date.now());
    if (forecast?.status !== "READY") return undefined;
    const timer = window.setInterval(() => setClockNow(Date.now()), 5_000);
    return () => window.clearInterval(timer);
  }, [forecast?.status, forecast?.validUntil]);
  const point = useMemo(
    () => forecast?.forecasts.find((item) => item.horizonMinutes === horizon) ?? null,
    [forecast, horizon],
  );
  const expired = forecast?.status === "READY"
    && clockNow > Date.parse(forecast.validUntil);
  const isBusy = forecast === null && (connection === "CONNECTING" || connection === "RECONNECTING");
  const disclaimer = forecast?.disclaimer || FALLBACK_DISCLAIMER;
  const rangeStyle = point
    ? ({
        "--forecast-reference-position": markerPosition(
          forecast?.referencePrice ?? point.projectedPrice,
          point.predictionInterval.lowerPrice,
          point.predictionInterval.upperPrice,
        ),
        "--forecast-target-position": markerPosition(
          point.projectedPrice,
          point.predictionInterval.lowerPrice,
          point.predictionInterval.upperPrice,
        ),
      } as CSSProperties)
    : undefined;

  return (
    <Panel
      title="Price forecast · Experimental"
      className="forecast-panel"
      aria-label="Price forecast"
      aria-describedby="forecast-disclaimer"
      aria-busy={isBusy}
      action={(
        <div className="forecast-horizon" role="group" aria-label="Forecast horizon">
          {HORIZONS.map((item) => (
            <button
              key={item.value}
              type="button"
              className={horizon === item.value ? "is-active" : ""}
              aria-label={item.accessibleLabel}
              aria-pressed={horizon === item.value}
              onClick={() => setHorizon(item.value)}
            >
              {item.label}
            </button>
          ))}
        </div>
      )}
    >
      <div className="forecast-panel__content">
        {isBusy ? (
          <div className="forecast-status" role="status" aria-live="polite" aria-atomic="true">
            <strong>Loading forecast</strong>
            <p>Waiting for the latest projection from the backend.</p>
          </div>
        ) : forecast?.status !== "READY" || expired ? (
          <ForecastStatusMessage forecast={forecast} expired={expired} />
        ) : !point || forecast.referencePrice === null ? (
          <div className="forecast-status" role="status">
            <strong>Horizon unavailable</strong>
            <p>No {horizon === 15 ? "15-minute" : "one-hour"} projection was returned.</p>
          </div>
        ) : (
          <div className="forecast-grid">
            <section className="forecast-summary" aria-label="Projected outcome">
              <span className="forecast-eyebrow">Projected price</span>
              <strong className="forecast-price">{formatPrice(point.projectedPrice, symbol)} <small>USDT</small></strong>
              <div className={`forecast-direction ${directionClass(point.direction.label)}`}>
                <span>{directionCopy(point.direction.label)}</span>
                <strong>{percentage(point.projectedReturnPercent, true)}</strong>
              </div>
              <dl className="forecast-reference">
                <div><dt>Reference</dt><dd>{formatPrice(forecast.referencePrice, symbol)} USDT</dd></div>
                <div><dt>Target</dt><dd>{formatTime(point.targetTime)} UTC</dd></div>
              </dl>
            </section>

            <section className="forecast-interval" aria-label={`${formatDecimal(point.predictionInterval.confidenceLevelPercent, 0)} percent prediction interval`}>
              <div className="forecast-section-heading">
                <span>{formatDecimal(point.predictionInterval.confidenceLevelPercent, 0)}% prediction interval</span>
                <small>{percentage(point.predictionInterval.lowerReturnPercent, true)} to {percentage(point.predictionInterval.upperReturnPercent, true)}</small>
              </div>
              <div className="forecast-range" style={rangeStyle} aria-hidden="true">
                <span className="forecast-range__band" />
                <span className="forecast-range__reference" />
                <span className="forecast-range__target" />
              </div>
              <div className="forecast-range-labels">
                <span><span className="sr-only">Lower bound: </span>{formatPrice(point.predictionInterval.lowerPrice, symbol)} USDT</span>
                <span><span className="sr-only">Upper bound: </span>{formatPrice(point.predictionInterval.upperPrice, symbol)} USDT</span>
              </div>
              <div className="forecast-range-legend" aria-hidden="true">
                <span><i className="forecast-legend-reference" />Reference</span>
                <span><i className="forecast-legend-target" />Projection</span>
              </div>
            </section>

            <section className="forecast-probabilities" aria-label="Direction probabilities">
              <div className="forecast-section-heading">
                <span>Direction probabilities</span>
                <small>Stable within ±{formatDecimal(point.direction.stableThresholdPercent, 2)}%</small>
              </div>
              <ProbabilityRow label="Rise" value={point.direction.upProbabilityPercent} tone="up" />
              <ProbabilityRow label="Stable" value={point.direction.stableProbabilityPercent} tone="stable" />
              <ProbabilityRow label="Fall" value={point.direction.downProbabilityPercent} tone="down" />
            </section>

            <section className="forecast-validation" aria-label="Backtest metrics">
              <div className="forecast-section-heading">
                <span>{point.backtest ? "Historical backtest" : "Scenario information"}</span>
                <small>{modelCopy(point)}{point.backtest ? ` · ${formatInteger(point.backtest.samples)} samples` : ""}</small>
              </div>
              {point.backtest ? (
                <dl>
                  <div><dt>MAE</dt><dd>{percentage(point.backtest.maePercent)}</dd></div>
                  <div><dt>RMSE</dt><dd>{percentage(point.backtest.rmsePercent)}</dd></div>
                  <div><dt>Direction accuracy</dt><dd>{percentage(point.backtest.directionalAccuracyPercent)}</dd></div>
                  <div><dt>Interval coverage</dt><dd>{percentage(point.backtest.intervalCoveragePercent)}</dd></div>
                </dl>
              ) : (
                <div className="forecast-simulation-note">
                  <strong>Simulation only</strong>
                  <p>No predictive model or historical backtest is running in the local fallback.</p>
                </div>
              )}
            </section>
          </div>
        )}

        <div className="forecast-meta">
          {forecast ? (
            <span>
              {formatInteger(forecast.dataQuality.closedCandlesUsed)} closed candles · {formatDecimal(forecast.dataQuality.coveragePercent, 1)}% coverage · generated {formatTime(forecast.generatedAt)} UTC
            </span>
          ) : <span>Forecast metadata unavailable</span>}
        </div>
        <aside className="forecast-disclaimer" id="forecast-disclaimer" role="note" aria-label="Forecast disclaimer">
          {disclaimer}
        </aside>
      </div>
    </Panel>
  );
});
