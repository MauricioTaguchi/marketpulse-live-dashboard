import { lazy, memo, Suspense, useMemo } from "react";
import { DashboardFooter } from "../components/DashboardFooter";
import { AnalyticalKpisPanel } from "../components/AnalyticalKpisPanel";
import { ForecastPanel } from "../components/ForecastPanel";
import { MetricStrip, type MetricItem } from "../components/MetricStrip";
import { Panel } from "../components/Panel";
import { PipelineFlow } from "../components/PipelineFlow";
import { RecentTradesTable } from "../components/RecentTradesTable";
import { WatchlistTable } from "../components/WatchlistTable";
import { formatCompactAmount, formatDecimal, formatInteger, formatPercent, formatPrice } from "../lib/format";
import type { ChartInterval, LiveDashboardState, MarketSymbol, Theme } from "../types/market";

const MarketChart = lazy(() =>
  import("../components/MarketChart").then((module) => ({ default: module.MarketChart })),
);

export const OverviewView = memo(function OverviewView({ state, symbol, interval, theme, onSymbolChange, onIntervalChange }: { state: LiveDashboardState; symbol: MarketSymbol; interval: ChartInterval; theme: Theme; onSymbolChange: (symbol: MarketSymbol) => void; onIntervalChange: (interval: ChartInterval) => void }) {
  const metrics = useMemo<MetricItem[]>(() => {
    const ticker = state.ticker;
    const { bidPrice, askPrice } = ticker;
    const spread = bidPrice === null || askPrice === null || bidPrice <= 0 || askPrice < bidPrice
      ? null
      : 200 * (askPrice - bidPrice) / (askPrice + bidPrice);
    return [
      { label: "Price (USDT)", value: formatPrice(ticker.lastPrice, symbol) },
      { label: "24h change", value: formatPercent(ticker.priceChangePercent24h), tone: ticker.priceChangePercent24h >= 0 ? "positive" : "negative", direction: ticker.priceChangePercent24h >= 0 ? "up" : "down" },
      { label: "24h volume (USDT)", value: formatCompactAmount(ticker.quoteVolume24h) },
      { label: "Spread", value: spread === null ? "—" : `${formatDecimal(spread, 4)}%` },
      { label: "Latency", value: `${formatInteger(ticker.latencyMs)} ms` },
    ];
  }, [state.ticker, symbol]);

  return (
    <>
      <MetricStrip items={metrics} />
      <ForecastPanel forecast={state.forecast} symbol={symbol} connection={state.connection} />
      <div className="overview-grid">
        <Suspense fallback={<Panel title={`${symbol} · 1 min candles`} className="market-chart-panel"><div className="chart-loading" role="status">Loading chart…</div></Panel>}>
          <MarketChart candles={state.candles} symbol={symbol} interval={interval} theme={theme} onIntervalChange={onIntervalChange} />
        </Suspense>
        <aside className="market-rail" aria-label="Market context">
          <Panel title="Market now" className="watchlist-panel" bodyClassName="panel__body--flush"><WatchlistTable rows={state.watchlist} selected={symbol} onSelect={onSymbolChange} /></Panel>
          <Panel title="Recent trades" className="trades-panel" bodyClassName="panel__body--flush"><RecentTradesTable trades={state.trades} symbol={symbol} /></Panel>
        </aside>
      </div>
      <AnalyticalKpisPanel kpis={state.kpis} symbol={symbol} />
      <Panel title="Pipeline health" className="pipeline-health-panel"><PipelineFlow pipeline={state.pipeline} variant="overview" /></Panel>
      <DashboardFooter updatedAt={state.serverTime} view="overview" demo={state.dataMode === "DEMO"} />
    </>
  );
});
