import { lazy, memo, Suspense, useMemo } from "react";
import { DashboardFooter } from "../components/DashboardFooter";
import { MetricStrip, type MetricItem } from "../components/MetricStrip";
import { Panel } from "../components/Panel";
import { PersistenceList } from "../components/PersistenceList";
import { PipelineFlow } from "../components/PipelineFlow";
import { QualityTable } from "../components/QualityTable";
import { StreamHealthTable } from "../components/StreamHealthTable";
import { formatDecimal, formatInteger } from "../lib/format";
import type { ChartInterval, LiveDashboardState, Theme } from "../types/market";

const PipelineMetricsChart = lazy(() =>
  import("../components/PipelineMetricsChart").then((module) => ({ default: module.PipelineMetricsChart })),
);

export const PipelineView = memo(function PipelineView({ state, interval, theme, onIntervalChange }: { state: LiveDashboardState; interval: ChartInterval; theme: Theme; onIntervalChange: (interval: ChartInterval) => void }) {
  const metrics = useMemo<MetricItem[]>(() => [
    { label: "Throughput", value: state.pipeline.throughput > 0 ? `${formatInteger(state.pipeline.throughput)} events/s` : "—" },
    { label: "Ingestion latency p95", value: state.pipeline.latencyP95Ms > 0 ? `${formatInteger(state.pipeline.latencyP95Ms)} ms` : "—" },
    { label: "Last event age", value: `${formatDecimal(state.pipeline.lastEventAgeSeconds, 1)} s` },
    { label: "Reconnects · 24h", value: formatInteger(state.pipeline.reconnects24h) },
    { label: "1h candle coverage", value: state.pipeline.candleCoverage1h > 0 ? `${formatDecimal(state.pipeline.candleCoverage1h, 0)}%` : "—" },
  ], [state.pipeline]);

  return (
    <>
      <MetricStrip items={metrics} />
      <div className="pipeline-top-grid">
        <Suspense fallback={<Panel title="Throughput and latency" className="pipeline-chart-panel"><div className="chart-loading" role="status">Loading chart…</div></Panel>}>
          <PipelineMetricsChart history={state.pipeline.history} interval={interval} theme={theme} onIntervalChange={onIntervalChange} />
        </Suspense>
        <Panel title="Stream health" className="stream-health-panel" bodyClassName="panel__body--flush"><StreamHealthTable streams={state.pipeline.streams} /></Panel>
      </div>
      <Panel title="Operational pipeline" className="pipeline-operational-panel"><PipelineFlow pipeline={state.pipeline} variant="detail" /></Panel>
      <div className="pipeline-bottom-grid">
        <Panel title="Data quality" bodyClassName="panel__body--flush"><QualityTable metrics={state.pipeline.quality} /></Panel>
        <Panel title="Persistence"><PersistenceList metrics={state.pipeline.persistence} /></Panel>
      </div>
      <DashboardFooter updatedAt={state.serverTime} view="pipeline" demo={state.dataMode === "DEMO"} />
    </>
  );
});
