import { memo } from "react";
import { formatDecimal, formatInteger, formatPrice } from "../lib/format";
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
      <dl className="analytical-kpis">
        <div>
          <dt title="Standard deviation of 60 one-minute candle log returns">Realized volatility · 1h</dt>
          <dd>{optionalPercent(kpis.realizedVolatility1hPercent, kpis.volatilityCoverageComplete)}</dd>
        </div>
        <div>
          <dt title="100 × (aggressive buy notional − aggressive sell notional) / total">Aggressor imbalance · 5m</dt>
          <dd className={imbalance === null ? "" : imbalance >= 0 ? "positive" : "negative"}>
            {optionalPercent(imbalance)}
          </dd>
        </div>
        <div>
          <dt title="Volume-weighted average trade price over the window">VWAP · 5m (USDT)</dt>
          <dd>{kpis.vwap5m === null ? "—" : formatPrice(kpis.vwap5m, symbol)}</dd>
        </div>
        <div>
          <dt title="Number of valid trades in the rolling window">Trades · 5m</dt>
          <dd>{formatInteger(kpis.tradeCount5m)}</dd>
        </div>
        <div>
          <dt title="Relative difference between the best ask and bid, in basis points">Spread</dt>
          <dd>{kpis.spreadBps === null ? "—" : `${formatDecimal(kpis.spreadBps, 2)} bps`}</dd>
        </div>
      </dl>
    </Panel>
  );
});
