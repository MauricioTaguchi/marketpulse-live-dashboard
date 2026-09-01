import { startTransition, useCallback, useState } from "react";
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
  const state = useMarketStream(symbol, marketInterval);

  const handleViewChange = useCallback((nextView: ViewId) => {
    startTransition(() => setView(nextView));
  }, []);
  const handleSymbolChange = useCallback((nextSymbol: MarketSymbol) => {
    startTransition(() => setSymbol(nextSymbol));
  }, []);

  return (
    <div className="app-shell">
      <a className="skip-link" href="#main-content">Skip to content</a>
      <AppHeader view={view} symbol={symbol} connection={state.connection} theme={theme} onViewChange={handleViewChange} onSymbolChange={handleSymbolChange} onThemeToggle={toggleTheme} />
      <main className="dashboard" id="main-content" tabIndex={-1}>
        {view === "overview" ? (
          <OverviewView state={state} symbol={symbol} interval={marketInterval} theme={theme} onSymbolChange={handleSymbolChange} onIntervalChange={setMarketInterval} />
        ) : (
          <PipelineView state={state} interval={pipelineInterval} theme={theme} onIntervalChange={setPipelineInterval} />
        )}
      </main>
    </div>
  );
}
