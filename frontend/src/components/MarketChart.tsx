import { memo, useMemo } from "react";
import type { ApexOptions } from "apexcharts";
import ReactApexChart from "react-apexcharts/core";
import "apexcharts/candlestick";
import "apexcharts/bar";
import "apexcharts/features/annotations";
import "apexcharts/features/keyboard";
import { formatDecimal, formatPrice, symbolLabel, INTERVAL_LABEL } from "../lib/format";
import type { Candle, ChartInterval, MarketSymbol, Theme } from "../types/market";
import { ExpandIcon } from "./icons";
import { IntervalControl } from "./IntervalControl";
import { Panel } from "./Panel";

function bounds(candles: Candle[]): { min: number; max: number } {
  if (candles.length === 0) return { min: 0, max: 1 };
  let min = Number.POSITIVE_INFINITY;
  let max = Number.NEGATIVE_INFINITY;
  for (const candle of candles) {
    if (candle.low < min) min = candle.low;
    if (candle.high > max) max = candle.high;
  }
  const padding = Math.max((max - min) * 0.08, max * 0.0005);
  return { min: min - padding, max: max + padding };
}

interface MarketChartProps {
  candles: Candle[];
  symbol: MarketSymbol;
  interval: ChartInterval;
  theme: Theme;
  onIntervalChange: (interval: ChartInterval) => void;
}

export const MarketChart = memo(function MarketChart({ candles, symbol, interval, theme, onIntervalChange }: MarketChartProps) {
  const last = candles[candles.length - 1];
  const previous = candles[candles.length - 2];
  const rising = !previous || !last || last.close >= previous.close;
  const palette = theme === "dark"
    ? { text: "#aeb9c4", grid: "#1b2731", border: "#24303b", panel: "#111821", up: "#2dd4a3", down: "#ff5c70" }
    : { text: "#536475", grid: "#e4eaf0", border: "#d7e0e8", panel: "#ffffff", up: "#067354", down: "#b3263d" };
  const chartBounds = useMemo(() => bounds(candles), [candles]);
  const candleSeries = useMemo(() => [{
    name: "Price",
    data: candles.map((candle) => ({
      x: new Date(candle.openTime).getTime(),
      y: [candle.open, candle.high, candle.low, candle.close],
    })),
  }], [candles]);
  const volumeSeries = useMemo(() => [{
    name: "Volume",
    data: candles.map((candle) => ({
      x: new Date(candle.openTime).getTime(),
      y: candle.volume,
      fillColor: candle.close >= candle.open ? palette.up : palette.down,
    })),
  }], [candles, palette.down, palette.up]);

  // ApexCharts propagates option updates across a group, including chart IDs
  // and types. Let React update the price and volume series independently.
  const commonChart = useMemo<ApexOptions["chart"]>(() => ({
    background: "transparent",
    foreColor: palette.text,
    toolbar: { show: false },
    zoom: { enabled: false },
    animations: {
      enabled: !window.matchMedia?.("(prefers-reduced-motion: reduce)").matches,
      easing: "linear",
      dynamicAnimation: { speed: 160 },
    },
  }), [palette.text]);
  const priceOptions = useMemo<ApexOptions>(() => ({
    chart: { ...commonChart, id: "market-price", type: "candlestick" },
    theme: { mode: theme },
    plotOptions: { candlestick: { colors: { upward: palette.up, downward: palette.down }, wick: { useFillColor: true } } },
    grid: { borderColor: palette.grid, strokeDashArray: 0, padding: { left: 4, right: 8, top: 0, bottom: -8 } },
    xaxis: { type: "datetime", labels: { show: false, datetimeUTC: true }, axisBorder: { show: false }, axisTicks: { show: false }, tooltip: { enabled: false } },
    yaxis: {
      opposite: true,
      min: chartBounds.min,
      max: chartBounds.max,
      tickAmount: 5,
      labels: { formatter: (value) => formatPrice(value, symbol), minWidth: 76, style: { fontSize: "12px" } },
      tooltip: { enabled: true },
    },
    annotations: last ? {
      yaxis: [{
        y: last.close,
        borderColor: rising ? palette.up : palette.down,
        strokeDashArray: 2,
        label: {
          text: formatPrice(last.close, symbol),
          borderColor: rising ? palette.up : palette.down,
          style: { background: rising ? "#2a9f7c" : "#d84d60", color: "#fff", fontSize: "11px", fontWeight: 600 },
        },
      }],
    } : undefined,
    tooltip: { shared: false, theme, x: { format: "HH:mm · MM/dd" } },
    dataLabels: { enabled: false },
    stroke: { width: 1 },
  }), [chartBounds.max, chartBounds.min, commonChart, last, palette.down, palette.grid, palette.up, rising, symbol, theme]);

  const volumeOptions = useMemo<ApexOptions>(() => ({
    chart: { ...commonChart, id: "market-volume", type: "bar" },
    theme: { mode: theme },
    plotOptions: { bar: { columnWidth: "62%", borderRadius: 0 } },
    fill: { opacity: 0.72 },
    grid: { borderColor: palette.grid, padding: { left: 4, right: 8, top: -14, bottom: -2 } },
    xaxis: {
      type: "datetime",
      labels: { datetimeUTC: true, format: "HH:mm", style: { fontSize: "12px" }, hideOverlappingLabels: true },
      axisBorder: { color: palette.border },
      axisTicks: { show: false },
      tooltip: { enabled: false },
    },
    yaxis: { opposite: true, tickAmount: 2, labels: { formatter: (value) => value >= 1_000 ? `${formatDecimal(value / 1_000, 1)}K` : formatDecimal(value, 0), minWidth: 76, style: { fontSize: "12px" } } },
    tooltip: { theme, x: { format: "HH:mm · MM/dd" }, y: { formatter: (value) => formatDecimal(value, 2) } },
    dataLabels: { enabled: false },
    legend: { show: false },
  }), [commonChart, palette.border, palette.grid, theme]);

  const requestFullscreen = () => {
    const panel = document.getElementById("market-chart-panel");
    if (panel?.requestFullscreen) void panel.requestFullscreen();
  };

  const priceDelta = last && previous ? last.close - previous.close : 0;
  const percentDelta = previous?.close ? (priceDelta / previous.close) * 100 : 0;

  return (
    <Panel
      id="market-chart-panel"
      className="market-chart-panel"
      title={`${symbolLabel(symbol)} · ${INTERVAL_LABEL[interval]} candles`}
      action={<div className="chart-actions"><IntervalControl value={interval} onChange={onIntervalChange} supportedIntervals={["1m"]} /><button className="icon-button chart-expand" type="button" onClick={requestFullscreen} aria-label="View chart in full screen"><ExpandIcon /></button></div>}
    >
      {last ? (
        <div className={`ohlc-row ${rising ? "positive" : "negative"}`} aria-live="polite">
          <span><b>O</b> {formatPrice(last.open, symbol)}</span>
          <span><b>H</b> {formatPrice(last.high, symbol)}</span>
          <span><b>L</b> {formatPrice(last.low, symbol)}</span>
          <span><b>C</b> {formatPrice(last.close, symbol)}</span>
          <span>{priceDelta >= 0 ? "+" : ""}{formatPrice(priceDelta, symbol)} ({percentDelta >= 0 ? "+" : ""}{formatDecimal(percentDelta, 2)}%)</span>
        </div>
      ) : null}
      <div className="price-chart" role="img" aria-label={`${symbolLabel(symbol)} candlestick chart`}>
        <ReactApexChart key={`${symbol}-${interval}-price`} options={priceOptions} series={candleSeries} type="candlestick" height="100%" />
      </div>
      <div className="volume-label">Volume <span className={rising ? "positive" : "negative"}>{last ? formatDecimal(last.volume, 2) : "—"}</span></div>
      <div className="volume-chart" role="img" aria-label={`${symbolLabel(symbol)} volume chart`}>
        <ReactApexChart key={`${symbol}-${interval}-volume`} options={volumeOptions} series={volumeSeries} type="bar" height="100%" />
      </div>
    </Panel>
  );
});
