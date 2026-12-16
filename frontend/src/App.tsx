import { startTransition, useCallback, useState } from "react";
import { runtimeConfig } from "./config";
import { AppHeader } from "./components/AppHeader";
import { useMarketStream } from "./hooks/useMarketStream";
import { useTheme } from "./hooks/useTheme";
import type { ChartInterval, MarketSymbol, ViewId } from "./types/market";
import { OverviewView } from "./views/OverviewView";
import { PipelineView } from "./views/PipelineView";

export default function App() {
  const [view, setView] = useState<ViewId>("overview");
  const [symbol, setSymbol] = useState<MarketSymbol>("BTCUSDT");
  const [marketInterval, setMarketInterval] = useState<ChartInterval>("1m");
  const [pipelineInterval, setPipelineInterval] = useState<ChartInterval>("15m");
  const { theme, toggleTheme } = useTheme();
  const [localOnly, setLocalOnly] = useState<boolean>(runtimeConfig.forceDemo);
  const state = useMarketStream(symbol, marketInterval, localOnly);
  const simulated = state.dataMode === "DEMO";
  const headerStatus = simulated && state.connection === "LIVE" ? "DEMO" : state.connection;
  const source = simulated ? "Simulated data" : "Binance Spot";
  const detail = simulated
    ? localOnly ? "Local simulator"
      : state.connection === "LIVE" ? "Server demo"
      : state.connection === "DEMO" ? "Local fallback · retrying server"
      : "Sample values · waiting for server"
    : state.connection === "LIVE" ? "Public market feed" : "Last known prices";

  const handleViewChange = useCallback((nextView: ViewId) => {
    startTransition(() => setView(nextView));
  }, []);
  const handleSymbolChange = useCallback((nextSymbol: MarketSymbol) => {
    startTransition(() => setSymbol(nextSymbol));
  }, []);

  return (
    <div className="app-shell">
      <a className="skip-link" href="#main-content">Skip to content</a>
      <AppHeader view={view} symbol={symbol} connection={headerStatus} theme={theme} onViewChange={handleViewChange} onSymbolChange={handleSymbolChange} onThemeToggle={toggleTheme} />
      <main className="dashboard" id="main-content" tabIndex={-1}>
        <div className="source-bar">
          <div aria-live="polite" aria-atomic="true">
            <strong>{source}</strong>
            <span>{detail}</span>
          </div>
          {!runtimeConfig.forceDemo && (
            <button type="button" onClick={() => setLocalOnly((current) => !current)}>
              {localOnly ? "Connect to server" : "Use local demo"}
            </button>
          )}
        </div>
        {view === "overview" ? (
          <OverviewView state={state} symbol={symbol} interval={marketInterval} theme={theme} onSymbolChange={handleSymbolChange} onIntervalChange={setMarketInterval} />
        ) : (
          <PipelineView state={state} interval={pipelineInterval} theme={theme} onIntervalChange={setPipelineInterval} />
        )}
      </main>
    </div>
  );
}
