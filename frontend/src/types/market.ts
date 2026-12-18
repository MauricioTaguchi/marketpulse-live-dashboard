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

export const FORECAST_HORIZONS = [15, 60] as const;
export type ForecastHorizonMinutes = (typeof FORECAST_HORIZONS)[number];
export type ForecastStatus = "READY" | "DISABLED" | "INSUFFICIENT_DATA" | "STALE_DATA" | "UNAVAILABLE";
export type ForecastDirection = "UP" | "STABLE" | "DOWN";
export type ForecastModel = "EWMA_LOG_RETURN" | "NAIVE_RANDOM_WALK" | "DEMO_SCENARIO";
export type ForecastProbabilityBasis = "EMPIRICAL_RESIDUAL_FREQUENCY" | "DEMO_SCENARIO";

export interface ForecastPredictionInterval {
  confidenceLevelPercent: number;
  lowerPrice: number;
  upperPrice: number;
  lowerReturnPercent: number;
  upperReturnPercent: number;
}

export interface ForecastDirectionProbabilities {
  stableThresholdPercent: number;
  upProbabilityPercent: number;
  stableProbabilityPercent: number;
  downProbabilityPercent: number;
  label: ForecastDirection;
  probabilityBasis: ForecastProbabilityBasis;
}

export interface ForecastBacktest {
  samples: number;
  maePercent: number;
  rmsePercent: number;
  directionalAccuracyPercent: number;
  intervalCoveragePercent: number;
}

export interface ForecastPoint {
  horizonMinutes: ForecastHorizonMinutes;
  targetTime: string;
  selectedModel: ForecastModel;
  projectedPrice: number;
  projectedReturnPercent: number;
  predictionInterval: ForecastPredictionInterval;
  direction: ForecastDirectionProbabilities;
  backtest: ForecastBacktest | null;
}

export interface ForecastDataQuality {
  closedCandlesUsed: number;
  consecutiveCandles: number;
  coveragePercent: number;
  latestCandleAgeSeconds: number;
}

export interface ForecastSnapshot {
  schemaVersion: number;
  provider: string;
  symbol: MarketSymbol;
  interval: "1m";
  asOf: string | null;
  referencePrice: number | null;
  status: ForecastStatus;
  forecasts: ForecastPoint[];
  dataQuality: ForecastDataQuality;
  generatedAt: string;
  validUntil: string;
  statusMessage: string;
  disclaimer: string;
}

export interface Ticker {
  sequence: number;
  symbol: MarketSymbol;
  eventTime: string;
  lastPrice: number;
  priceChangePercent24h: number;
  quoteVolume24h: number;
  highPrice24h: number;
  lowPrice24h: number;
  bidPrice: number | null;
  askPrice: number | null;
  latencyMs: number;
}

export interface Candle {
  sequence: number;
  lastTradeId?: number;
  sourceEventTime?: string;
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
  lastEvent: string | null;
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
  candleCoverage1h: number | null;
  stages: PipelineStage[];
  history: PipelinePoint[];
  streams: StreamHealth[];
  quality: QualityMetric[];
  persistence: PersistenceMetric[];
}

export interface AnalyticalKpis {
  sequence: number;
  return24hPercent: number;
  spreadAbsolute: number | null;
  spreadBps: number | null;
  realizedVolatility1hPercent: number | null;
  volatilityCoverageComplete: boolean;
  aggressionImbalance5mPercent: number | null;
  volatilityAsOf: string | null;
  tradeWindowTruncated: boolean;
  aggressionNotional5m: number | null;
  tradeCount5m: number | null;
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
  watchlistVersions: Partial<Record<MarketSymbol, number>>;
  kpis: AnalyticalKpis;
  forecast: ForecastSnapshot | null;
  pipeline: PipelineSnapshot;
}

export type LiveEventType =
  | "TICKER"
  | "CANDLE"
  | "TRADE"
  | "WATCHLIST"
  | "KPI"
  | "FORECAST"
  | "PIPELINE";

export interface LiveEnvelope<T = unknown> {
  provider?: string;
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
}
