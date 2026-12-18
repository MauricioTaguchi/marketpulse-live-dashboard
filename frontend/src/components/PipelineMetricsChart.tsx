import { memo, useMemo } from "react";
import type { ApexOptions } from "apexcharts";
import ReactApexChart from "react-apexcharts/core";
import "apexcharts/line";
import "apexcharts/features/legend";
import "apexcharts/features/keyboard";
import { formatDecimal, formatInteger, INTERVAL_LABEL } from "../lib/format";
import type { ChartInterval, PipelinePoint, Theme } from "../types/market";
import { ExpandIcon } from "./icons";
import { IntervalControl } from "./IntervalControl";
import { Panel } from "./Panel";

const WINDOW_MS: Record<ChartInterval, number> = {
  "1m": 60_000,
  "5m": 300_000,
  "15m": 900_000,
  "1h": 3_600_000,
};

export const PipelineMetricsChart = memo(function PipelineMetricsChart({ history, interval, theme, onIntervalChange }: { history: PipelinePoint[]; interval: ChartInterval; theme: Theme; onIntervalChange: (interval: ChartInterval) => void }) {
  const palette = theme === "dark"
    ? { text: "#aeb9c4", grid: "#1b2731", throughput: "#41dbe7", latency: "#4e92ff" }
    : { text: "#536475", grid: "#e4eaf0", throughput: "#006d77", latency: "#1458b0" };
  const visibleHistory = useMemo(() => {
    const latest = history.at(-1);
    if (!latest) return history;
    const cutoff = new Date(latest.time).getTime() - WINDOW_MS[interval];
    return history.filter((point) => new Date(point.time).getTime() >= cutoff);
  }, [history, interval]);
  const series = useMemo(() => [
    { name: "Throughput (events/s)", data: visibleHistory.map((point) => [new Date(point.time).getTime(), point.throughput]) },
    { name: "Ingestion latency p95 (ms)", data: visibleHistory.map((point) => [new Date(point.time).getTime(), point.latencyP95Ms]) },
  ], [visibleHistory]);
  const options = useMemo<ApexOptions>(() => ({
    chart: { type: "line", background: "transparent", foreColor: palette.text, toolbar: { show: false }, zoom: { enabled: false }, animations: { enabled: !window.matchMedia?.("(prefers-reduced-motion: reduce)").matches, dynamicAnimation: { speed: 160 } } },
    colors: [palette.throughput, palette.latency],
    stroke: { width: [1.6, 1.4], curve: "straight" },
    dataLabels: { enabled: false },
    markers: { size: 0 },
    grid: { borderColor: palette.grid, padding: { left: 6, right: 4, top: 0, bottom: 0 } },
    legend: { position: "top", horizontalAlign: "left", fontSize: "12px", labels: { colors: palette.text }, markers: { size: 4 }, itemMargin: { horizontal: 8 } },
    xaxis: { type: "datetime", labels: { datetimeUTC: true, format: "HH:mm", style: { fontSize: "11px" }, hideOverlappingLabels: true }, axisBorder: { color: palette.grid }, axisTicks: { show: false } },
    yaxis: [
      { min: 0, tickAmount: 5, labels: { formatter: (value) => value >= 1_000 ? `${formatDecimal(value / 1_000, 1)}K` : formatInteger(value), style: { colors: palette.throughput, fontSize: "11px" } } },
      { opposite: true, min: 0, tickAmount: 5, labels: { formatter: (value) => `${formatInteger(value)} ms`, style: { colors: palette.latency, fontSize: "11px" } } },
    ],
    tooltip: { theme, x: { format: "HH:mm:ss" }, shared: true },
    noData: { text: "Waiting for live metrics…", align: "center", verticalAlign: "middle", style: { color: palette.text, fontSize: "13px" } },
  }), [palette.grid, palette.latency, palette.text, palette.throughput, theme]);

  const requestFullscreen = () => {
    const panel = document.getElementById("pipeline-chart-panel");
    if (panel?.requestFullscreen) void panel.requestFullscreen();
  };

  return (
    <Panel id="pipeline-chart-panel" className="pipeline-chart-panel" title={`Throughput and latency · last ${INTERVAL_LABEL[interval]}`} action={<div className="chart-actions"><IntervalControl value={interval} onChange={onIntervalChange} /><button className="icon-button chart-expand" type="button" onClick={requestFullscreen} aria-label="View chart in full screen"><ExpandIcon /></button></div>}>
      <div className="pipeline-chart" role="img" aria-label="Pipeline throughput and latency chart">
        <ReactApexChart options={options} series={series} type="line" height="100%" />
      </div>
    </Panel>
  );
});
