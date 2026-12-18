import { memo } from "react";
import { formatDecimal, formatInteger, formatPrice, formatTime } from "../lib/format";
import type { AnalyticalKpis, MarketSymbol } from "../types/market";
import { Panel } from "./Panel";

function optionalPercent(value: number | null, covered = true): string {
  return value !== null && covered ? `${formatDecimal(value, 2)}%` : "Waiting for coverage";
}

export const AnalyticalKpisPanel = memo(function AnalyticalKpisPanel({
  kpis,
  symbol,
}: {
  kpis: AnalyticalKpis;
  symbol: MarketSymbol;
}) {
  const imbalance = kpis.aggressionImbalance5mPercent;

  return (
    <Panel title="Analytical KPIs" className="analytical-kpis-panel">
      {kpis.tradeWindowTruncated && (
        <p role="status" className="kpi-note">Incomplete 5-minute window. Trade metrics will resume when all trades fit in memory.</p>
      )}
      <dl className="analytical-kpis">
        <div>
          <dt title="100 × square root of the sum of 60 squared one-minute log returns">Realized volatility · 1h</dt>
          <dd>
            {optionalPercent(kpis.realizedVolatility1hPercent, kpis.volatilityCoverageComplete)}
            {kpis.volatilityAsOf && (
              <time className="kpi-time" dateTime={kpis.volatilityAsOf} title={kpis.volatilityAsOf}>
                Last close {formatTime(kpis.volatilityAsOf)} UTC
              </time>
            )}
          </dd>
        </div>
        <div>
          <dt title="100 × (aggressive buy notional − aggressive sell notional) / total">Aggressor imbalance · 5m</dt>
          <dd className={imbalance === null ? "" : imbalance >= 0 ? "positive" : "negative"}>
            {kpis.tradeWindowTruncated ? "—" : optionalPercent(imbalance)}
            {kpis.aggressionNotional5m !== null && (
              <span className="kpi-time">{formatDecimal(kpis.aggressionNotional5m, 2)} USDT</span>
            )}
          </dd>
        </div>
        <div>
          <dt title="Volume-weighted average trade price over the window">VWAP · 5m (USDT)</dt>
          <dd>{kpis.vwap5m === null ? "—" : formatPrice(kpis.vwap5m, symbol)}</dd>
        </div>
        <div>
          <dt title="Number of valid trades in the rolling window">Trades · 5m</dt>
          <dd>{kpis.tradeCount5m === null ? "—" : formatInteger(kpis.tradeCount5m)}</dd>
        </div>
        <div>
          <dt title="Relative difference between the best ask and bid, in basis points">Spread</dt>
          <dd>{kpis.spreadBps === null ? "—" : `${formatDecimal(kpis.spreadBps, 2)} bps`}</dd>
        </div>
      </dl>
    </Panel>
  );
});
