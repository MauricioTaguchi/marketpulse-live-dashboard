import type { ChartInterval, MarketSymbol } from "./types/market";

const apiBase = (import.meta.env.VITE_API_BASE_URL as string | undefined)?.replace(/\/$/, "") ?? "";

function defaultWsUrl(): string {
  if (typeof window === "undefined") return "ws://localhost:8080/ws";
  const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
  return `${protocol}//${window.location.host}/ws`;
}

export const runtimeConfig = {
  apiBase,
  wsUrl: (import.meta.env.VITE_WS_URL as string | undefined) || defaultWsUrl(),
  forceDemo: import.meta.env.VITE_FORCE_DEMO === "true",
  requestTimeoutMs: 5_000,
  connectionTimeoutMs: 5_000,
  demoRecoveryRetryMs: 15_000,
  staleAfterMs: 6_000,
  liveQueueLimit: 512,
  candleLimit: 180,
  tradeLimit: 60,
  pipelineHistoryLimit: 720,
} as const;

export const endpoints = {
  markets: `${apiBase}/api/v1/markets`,
  marketSnapshot: (symbol: MarketSymbol) => `${apiBase}/api/v1/markets/${symbol}/snapshot`,
  candles: (symbol: MarketSymbol, interval: ChartInterval) =>
    `${apiBase}/api/v1/markets/${symbol}/candles?interval=${interval}&limit=180`,
  kpis: (symbol: MarketSymbol) => `${apiBase}/api/v1/markets/${symbol}/kpis`,
  forecast: (symbol: MarketSymbol) => `${apiBase}/api/v1/markets/${symbol}/forecast`,
  systemStatus: `${apiBase}/api/v1/system/status`,
} as const;

export const topics = {
  snapshot: (symbol: MarketSymbol) => `/topic/market/${symbol}/snapshot`,
  candle: (symbol: MarketSymbol) => `/topic/market/${symbol}/candle`,
  trades: (symbol: MarketSymbol) => `/topic/market/${symbol}/trades`,
  kpis: (symbol: MarketSymbol) => `/topic/market/${symbol}/kpis`,
  forecast: (symbol: MarketSymbol) => `/topic/market/${symbol}/forecast`,
  systemStatus: "/topic/system/status",
} as const;
