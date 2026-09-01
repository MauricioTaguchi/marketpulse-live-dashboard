export const MARKET_SYMBOLS = ["BTCUSDT", "ETHUSDT", "SOLUSDT"] as const;
export type MarketSymbol = (typeof MARKET_SYMBOLS)[number];

export const CHART_INTERVALS = ["1m", "5m", "15m", "1h"] as const;
export type ChartInterval = (typeof CHART_INTERVALS)[number];

export type ViewId = "overview" | "pipeline";
export type Theme = "dark" | "light";
export type ConnectionState =
  | "LIVE"
  | "DEMO"
  | "CONNECTING"
  | "RECONNECTING"
  | "STALE"
  | "OFFLINE";
export type HealthState = "HEALTHY" | "DEGRADED" | "DOWN";
export type TradeSide = "BUY" | "SELL";

export interface Ticker {
  sequence: number;
  symbol: MarketSymbol;
  eventTime: string;
  lastPrice: number;
  priceChangePercent24h: number;
  quoteVolume24h: number;
  highPrice24h: number;
  lowPrice24h: number;
  bidPrice: number;
  askPrice: number;
  latencyMs: number;
}

export interface Candle {
  sequence: number;
  symbol: MarketSymbol;
  interval: ChartInterval;
  openTime: string;
  closeTime: string;
  open: number;
  high: number;
  low: number;
  close: number;
  volume: number;
  closed: boolean;
}

export interface Trade {
  sequence: number;
  tradeId: string;
  symbol: MarketSymbol;
  eventTime: string;
  price: number;
  quantity: number;
  side: TradeSide;
}

export interface WatchlistItem {
  symbol: MarketSymbol;
  lastPrice: number;
  priceChangePercent24h: number;
  favorite?: boolean;
}

export interface PipelineStage {
  id: "source" | "backend" | "cache" | "database" | "socket" | "client";
  name: string;
  state: HealthState;
  eventsPerSecond: number;
  lastEvent: string;
  accumulatedLatencyMs: number;
}

export interface PipelinePoint {
  time: string;
  throughput: number;
  latencyP95Ms: number;
}

export interface StreamHealth {
  name: string;
  state: HealthState;
  freshnessSeconds: number;
  lastEvent: string;
  receivedEvents: number;
}

export interface QualityMetric {
  name: string;
  state: HealthState;
  value: string;
  window: string;
}

export interface PersistenceMetric {
  name: string;
  value: string;
  state: HealthState;
}

export interface PipelineSnapshot {
  sequence: number;
  throughput: number;
  latencyP95Ms: number;
  lastEventAgeSeconds: number;
  reconnects24h: number;
  candleCoverage1h: number;
  stages: PipelineStage[];
  history: PipelinePoint[];
  streams: StreamHealth[];
  quality: QualityMetric[];
  persistence: PersistenceMetric[];
}

export interface AnalyticalKpis {
  sequence: number;
  return24hPercent: number;
  spreadAbsolute: number;
  spreadBps: number;
  realizedVolatility1hPercent: number | null;
  volatilityCoverageComplete: boolean;
  aggressionImbalance5mPercent: number | null;
  aggressionNotional5m: number;
  tradeCount5m: number;
  vwap5m: number | null;
  computedAt: string;
}

export interface MarketSnapshot {
  provider: string;
  sequence: number;
  serverTime: string;
  ticker: Ticker;
  candles: Candle[];
  trades: Trade[];
  watchlist: WatchlistItem[];
  kpis: AnalyticalKpis;
  pipeline: PipelineSnapshot;
}

export type LiveEventType =
  | "TICKER"
  | "CANDLE"
  | "TRADE"
  | "WATCHLIST"
  | "KPI"
  | "PIPELINE";

export interface LiveEnvelope<T = unknown> {
  sequence: number;
  eventType: LiveEventType;
  symbol?: MarketSymbol;
  emittedAt: string;
  payload: T;
}

export interface LiveDashboardState extends MarketSnapshot {
  connection: ConnectionState;
  dataMode: "LIVE" | "DEMO";
  versions: Record<LiveEventType, number>;
  watchlistVersions: Partial<Record<MarketSymbol, number>>;
}
