import { endpoints, runtimeConfig } from "../config";
import { MARKET_SYMBOLS } from "../types/market";
import type {
  AnalyticalKpis,
  Candle,
  ChartInterval,
  ForecastDirection,
  ForecastHorizonMinutes,
  ForecastModel,
  ForecastPoint,
  ForecastSnapshot,
  ForecastStatus,
  HealthState,
  MarketSnapshot,
  MarketSymbol,
  PipelineSnapshot,
  Ticker,
  WatchlistItem,
} from "../types/market";

interface RawMarketSnapshot {
  provider?: string;
  symbol: string;
  version: number;
  lastPrice: number;
  bidPrice?: number | null;
  askPrice?: number | null;
  openPrice24h: number;
  priceChange?: number;
  priceChangePercent: number;
  highPrice24h: number;
  lowPrice24h: number;
  baseVolume24h?: number;
  quoteVolume24h: number;
  sourceEventTime: string;
  updatedAt: string;
  status?: string;
}

interface RawKpiSnapshot {
  provider?: string;
  version?: number;
  return24hPercent?: number | null;
  spreadAbsolute?: number | null;
  spreadBps?: number | null;
  realizedVolatility1hPercent?: number | null;
  volatilityCoverageComplete?: boolean;
  volatilityAsOf?: string | null;
  tradeWindowTruncated?: boolean;
  aggressionImbalance5mPercent?: number | null;
  aggressionNotional5m?: number | null;
  tradeCount5m?: number | null;
  vwap5m?: number | null;
  computedAt?: string;
}

interface RawCandle {
  provider: string;
  symbol: string;
  interval: string;
  openTime: string;
  closeTime: string;
  openPrice: number;
  highPrice: number;
  lowPrice: number;
  closePrice: number;
  baseVolume: number;
  closed: boolean;
  lastTradeId?: number;
  sourceEventTime?: string;
}

interface RawSystemStatus {
  provider?: string;
  state?: string;
  connected?: boolean;
  redisAvailable?: boolean;
  lastEventAt?: string;
  checkedAt?: string;
  candleCoverage1h?: number | null;
  streams?: unknown;
}

function asRecord(value: unknown): Record<string, unknown> {
  return typeof value === "object" && value !== null ? (value as Record<string, unknown>) : {};
}

function numberValue(value: unknown, fallback = 0): number {
  const number = typeof value === "number" ? value : Number(value);
  return Number.isFinite(number) ? number : fallback;
}

function nullableNumber(value: unknown): number | null {
  if (value === null || value === undefined || value === "") return null;
  const number = typeof value === "number" ? value : Number(value);
  return Number.isFinite(number) ? number : null;
}

function stringValue(value: unknown, fallback: string): string {
  return typeof value === "string" && value.length > 0 ? value : fallback;
}

function strictString(value: unknown): string | null {
  return typeof value === "string" && value.trim().length > 0 ? value : null;
}

function instantValue(value: unknown): string | null {
  const text = strictString(value);
  return text !== null && Number.isFinite(Date.parse(text)) ? text : null;
}

function finiteNumber(value: unknown): number | null {
  if (value === null || value === undefined || value === "") return null;
  const parsed = typeof value === "number" ? value : Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

function forecastStatus(value: unknown): ForecastStatus | null {
  const status = String(value ?? "").toUpperCase();
  if (status === "READY" || status === "DISABLED" || status === "INSUFFICIENT_DATA" || status === "STALE_DATA" || status === "UNAVAILABLE") {
    return status;
  }
  return null;
}

function forecastDirection(value: unknown): ForecastDirection | null {
  const direction = String(value ?? "").toUpperCase();
  if (direction === "UP" || direction === "STABLE" || direction === "DOWN") return direction;
  return null;
}

function forecastModel(value: unknown): ForecastModel | null {
  const model = String(value ?? "").toUpperCase();
  if (model === "EWMA_LOG_RETURN" || model === "NAIVE_RANDOM_WALK") return model;
  return null;
}

function forecastDataQualityFromApi(value: unknown): ForecastSnapshot["dataQuality"] | null {
  const raw = asRecord(value);
  const closedCandlesUsed = finiteNumber(raw.closedCandlesUsed);
  const consecutiveCandles = finiteNumber(raw.consecutiveCandles);
  const coveragePercent = finiteNumber(raw.coveragePercent);
  const latestCandleAgeSeconds = finiteNumber(raw.latestCandleAgeSeconds);
  if (
    closedCandlesUsed === null
    || consecutiveCandles === null
    || coveragePercent === null
    || latestCandleAgeSeconds === null
    || closedCandlesUsed < 0
    || consecutiveCandles < 0
    || coveragePercent < 0
    || coveragePercent > 100
    || latestCandleAgeSeconds < 0
  ) return null;
  return { closedCandlesUsed, consecutiveCandles, coveragePercent, latestCandleAgeSeconds };
}

function forecastBacktestFromApi(value: unknown): NonNullable<ForecastPoint["backtest"]> | null {
  const raw = asRecord(value);
  const samples = finiteNumber(raw.samples);
  const maePercent = finiteNumber(raw.maePercent);
  const rmsePercent = finiteNumber(raw.rmsePercent);
  const directionalAccuracyPercent = finiteNumber(raw.directionalAccuracyPercent);
  const intervalCoveragePercent = finiteNumber(raw.intervalCoveragePercent);
  if (
    samples === null
    || maePercent === null
    || rmsePercent === null
    || directionalAccuracyPercent === null
    || intervalCoveragePercent === null
    || samples < 0
    || maePercent < 0
    || rmsePercent < 0
    || directionalAccuracyPercent < 0
    || directionalAccuracyPercent > 100
    || intervalCoveragePercent < 0
    || intervalCoveragePercent > 100
  ) return null;
  return { samples, maePercent, rmsePercent, directionalAccuracyPercent, intervalCoveragePercent };
}

function forecastPointFromApi(value: unknown): ForecastPoint | null {
  const raw = asRecord(value);
  const horizon = finiteNumber(raw.horizonMinutes);
  if (horizon !== 15 && horizon !== 60) return null;
  const predictionInterval = asRecord(raw.predictionInterval);
  const direction = asRecord(raw.direction);
  const targetTime = instantValue(raw.targetTime);
  const selectedModel = forecastModel(raw.selectedModel);
  const projectedPrice = finiteNumber(raw.projectedPrice);
  const projectedReturnPercent = finiteNumber(raw.projectedReturnPercent);
  const confidenceLevelPercent = finiteNumber(predictionInterval.confidenceLevelPercent);
  const lowerPrice = finiteNumber(predictionInterval.lowerPrice);
  const upperPrice = finiteNumber(predictionInterval.upperPrice);
  const lowerReturnPercent = finiteNumber(predictionInterval.lowerReturnPercent);
  const upperReturnPercent = finiteNumber(predictionInterval.upperReturnPercent);
  const stableThresholdPercent = finiteNumber(direction.stableThresholdPercent);
  const upProbabilityPercent = finiteNumber(direction.upProbabilityPercent);
  const stableProbabilityPercent = finiteNumber(direction.stableProbabilityPercent);
  const downProbabilityPercent = finiteNumber(direction.downProbabilityPercent);
  const label = forecastDirection(direction.label);
  const probabilityBasis = strictString(direction.probabilityBasis);
  const backtest = forecastBacktestFromApi(raw.backtest);
  const probabilityTotal = (upProbabilityPercent ?? 0) + (stableProbabilityPercent ?? 0) + (downProbabilityPercent ?? 0);

  if (
    targetTime === null
    || selectedModel === null
    || projectedPrice === null
    || projectedReturnPercent === null
    || confidenceLevelPercent === null
    || lowerPrice === null
    || upperPrice === null
    || lowerReturnPercent === null
    || upperReturnPercent === null
    || stableThresholdPercent === null
    || upProbabilityPercent === null
    || stableProbabilityPercent === null
    || downProbabilityPercent === null
    || label === null
    || probabilityBasis !== "EMPIRICAL_RESIDUAL_FREQUENCY"
    || backtest === null
    || projectedPrice <= 0
    || lowerPrice <= 0
    || upperPrice <= 0
    || lowerPrice > projectedPrice
    || projectedPrice > upperPrice
    || lowerReturnPercent > projectedReturnPercent
    || projectedReturnPercent > upperReturnPercent
    || confidenceLevelPercent <= 0
    || confidenceLevelPercent > 100
    || stableThresholdPercent < 0
    || [upProbabilityPercent, stableProbabilityPercent, downProbabilityPercent].some((probability) => probability < 0 || probability > 100)
    || Math.abs(probabilityTotal - 100) > 0.1
  ) return null;

  return {
    horizonMinutes: horizon as ForecastHorizonMinutes,
    targetTime,
    selectedModel,
    projectedPrice,
    projectedReturnPercent,
    predictionInterval: {
      confidenceLevelPercent,
      lowerPrice,
      upperPrice,
      lowerReturnPercent,
      upperReturnPercent,
    },
    direction: {
      stableThresholdPercent,
      upProbabilityPercent,
      stableProbabilityPercent,
      downProbabilityPercent,
      label,
      probabilityBasis: "EMPIRICAL_RESIDUAL_FREQUENCY",
    },
    backtest,
  };
}

export function forecastFromApi(value: unknown, selectedSymbol: MarketSymbol): ForecastSnapshot | null {
  const raw = asRecord(value);
  const hasAsOf = Object.prototype.hasOwnProperty.call(raw, "asOf");
  const hasReferencePrice = Object.prototype.hasOwnProperty.call(raw, "referencePrice");
  const schemaVersion = finiteNumber(raw.schemaVersion);
  const provider = strictString(raw.provider);
  const symbol = strictString(raw.symbol)?.toUpperCase() ?? null;
  const interval = strictString(raw.interval);
  const status = forecastStatus(raw.status);
  const asOf = raw.asOf === null ? null : instantValue(raw.asOf);
  const referencePrice = raw.referencePrice === null ? null : finiteNumber(raw.referencePrice);
  const generatedAt = instantValue(raw.generatedAt);
  const validUntil = instantValue(raw.validUntil);
  const statusMessage = strictString(raw.statusMessage);
  const disclaimer = strictString(raw.disclaimer);
  const dataQuality = forecastDataQualityFromApi(raw.dataQuality);
  if (
    schemaVersion !== 1
    || provider === null
    || symbol !== selectedSymbol
    || interval !== "1m"
    || status === null
    || !hasAsOf
    || !hasReferencePrice
    || (raw.asOf !== null && asOf === null)
    || (raw.referencePrice !== null && (referencePrice === null || referencePrice <= 0))
    || generatedAt === null
    || validUntil === null
    || statusMessage === null
    || disclaimer === null
    || dataQuality === null
    || !Array.isArray(raw.forecasts)
  ) return null;

  const forecasts = raw.forecasts.flatMap((item) => {
    const point = forecastPointFromApi(item);
    return point ? [point] : [];
  });
  if (status === "READY") {
    const horizons = new Set(forecasts.map((point) => point.horizonMinutes));
    if (
      asOf === null
      || referencePrice === null
      || referencePrice <= 0
      || forecasts.length !== raw.forecasts.length
      || forecasts.length !== 2
      || !horizons.has(15)
      || !horizons.has(60)
    ) return null;
  } else if (raw.forecasts.length > 0) {
    return null;
  }

  return {
    schemaVersion: 1,
    provider: provider.toUpperCase(),
    symbol: selectedSymbol,
    interval: "1m",
    asOf,
    referencePrice,
    status,
    forecasts,
    dataQuality,
    generatedAt,
    validUntil,
    statusMessage,
    disclaimer,
  };
}

async function getJson<T>(url: string): Promise<T> {
  const controller = new AbortController();
  const timeout = window.setTimeout(() => controller.abort(), runtimeConfig.requestTimeoutMs);
  try {
    const response = await fetch(url, {
      headers: { Accept: "application/json" },
      signal: controller.signal,
    });
    if (!response.ok) throw new Error(`HTTP ${response.status} at ${url}`);
    return (await response.json()) as T;
  } finally {
    window.clearTimeout(timeout);
  }
}

export function tickerFromApi(raw: RawMarketSnapshot, symbol: MarketSymbol): Ticker {
  const eventTime = stringValue(raw.sourceEventTime, new Date().toISOString());
  const updatedAt = stringValue(raw.updatedAt, eventTime);
  const price = numberValue(raw.lastPrice);
  return {
    sequence: numberValue(raw.version),
    symbol,
    eventTime,
    lastPrice: price,
    priceChangePercent24h: numberValue(raw.priceChangePercent),
    quoteVolume24h: numberValue(raw.quoteVolume24h),
    highPrice24h: numberValue(raw.highPrice24h),
    lowPrice24h: numberValue(raw.lowPrice24h),
    bidPrice: nullableNumber(raw.bidPrice),
    askPrice: nullableNumber(raw.askPrice),
    latencyMs: Math.max(0, new Date(updatedAt).getTime() - new Date(eventTime).getTime()),
  };
}

export function candleFromApi(
  raw: RawCandle,
  symbol: MarketSymbol,
  interval: ChartInterval,
  sequence = 0,
): Candle {
  const lastTradeId = nullableNumber(raw.lastTradeId);
  return {
    sequence,
    lastTradeId: lastTradeId !== null && lastTradeId >= 0 ? lastTradeId : undefined,
    sourceEventTime: instantValue(raw.sourceEventTime) ?? undefined,
    symbol,
    interval,
    openTime: raw.openTime,
    closeTime: raw.closeTime,
    open: numberValue(raw.openPrice),
    high: numberValue(raw.highPrice),
    low: numberValue(raw.lowPrice),
    close: numberValue(raw.closePrice),
    volume: numberValue(raw.baseVolume),
    closed: Boolean(raw.closed),
  };
}

function healthState(value: unknown): HealthState {
  const state = String(value ?? "").toUpperCase();
  if (["UP", "LIVE", "DEMO", "CONNECTED", "HEALTHY"].includes(state)) return "HEALTHY";
  if (["DEGRADED", "STALE", "RECONNECTING"].includes(state)) return "DEGRADED";
  return "DOWN";
}

export function kpisFromApi(
  raw: RawKpiSnapshot | null,
  fallbackReturn24h: number,
  now = Date.now(),
  sequence = 0,
): AnalyticalKpis {
  const truncated = raw?.tradeWindowTruncated === true;
  return {
    sequence: Math.max(0, sequence),
    return24hPercent: numberValue(raw?.return24hPercent, fallbackReturn24h),
    spreadAbsolute: nullableNumber(raw?.spreadAbsolute),
    spreadBps: nullableNumber(raw?.spreadBps),
    realizedVolatility1hPercent: nullableNumber(raw?.realizedVolatility1hPercent),
    volatilityCoverageComplete: Boolean(raw?.volatilityCoverageComplete),
    volatilityAsOf: instantValue(raw?.volatilityAsOf),
    tradeWindowTruncated: truncated,
    aggressionImbalance5mPercent: truncated ? null : nullableNumber(raw?.aggressionImbalance5mPercent),
    aggressionNotional5m: truncated ? null : nullableNumber(raw?.aggressionNotional5m),
    tradeCount5m: truncated ? null : nullableNumber(raw?.tradeCount5m),
    vwap5m: truncated ? null : nullableNumber(raw?.vwap5m),
    computedAt: stringValue(raw?.computedAt, new Date(now).toISOString()),
  };
}

function streamRecords(streams: unknown): Array<Record<string, unknown>> {
  if (Array.isArray(streams)) return streams.map(asRecord);
  const record = asRecord(streams);
  return Object.entries(record).map(([name, value]) => ({ name, ...asRecord(value) }));
}

export function pipelineFromApi(
  raw: RawSystemStatus,
  now = Date.now(),
  sequence = 0,
): PipelineSnapshot {
  const checkedAt = stringValue(raw.checkedAt, new Date(now).toISOString());
  const lastEventAt = stringValue(raw.lastEventAt, checkedAt);
  const records = streamRecords(raw.streams);
  const sourceState = raw.connected ? healthState(raw.state ?? "LIVE") : "DOWN";
  const sourceName = String(raw.provider ?? "BINANCE").toUpperCase() === "DEMO" ? "Simulator" : "Binance";
  const cacheState: HealthState = raw.redisAvailable === true
    ? "HEALTHY"
    : raw.redisAvailable === false
      ? "DOWN"
      : "DEGRADED";
  const freshnessSeconds = Math.max(0, (now - new Date(lastEventAt).getTime()) / 1_000);
  let throughput = numberValue(asRecord(raw).throughput);
  let streamThroughput = 0;
  let receivedTotal = 0;

  const streams = records.map((record, index) => {
    const eventsPerSecond = numberValue(record.eventsPerSecond ?? record.rate ?? record.throughput);
    const receivedEvents = numberValue(record.receivedEvents ?? record.count);
    streamThroughput += eventsPerSecond;
    receivedTotal += receivedEvents;
    const eventTime = stringValue(record.lastEventAt ?? record.lastEvent, lastEventAt);
    return {
      name: stringValue(record.name, `Stream ${index + 1}`),
      state: healthState(record.state ?? (raw.connected ? "HEALTHY" : "DOWN")),
      freshnessSeconds: numberValue(
        record.freshnessSeconds,
        Math.max(0, (now - new Date(eventTime).getTime()) / 1_000),
      ),
      lastEvent: eventTime,
      receivedEvents,
    };
  });
  if (throughput <= 0) throughput = streamThroughput;

  const commonState: HealthState = sourceState === "HEALTHY" ? "HEALTHY" : "DEGRADED";
  const stageNames: PipelineSnapshot["stages"] = [
    { id: "source", name: sourceName, state: sourceState, eventsPerSecond: throughput, lastEvent: lastEventAt, accumulatedLatencyMs: 0 },
    { id: "backend", name: "Spring Boot", state: commonState, eventsPerSecond: throughput, lastEvent: lastEventAt, accumulatedLatencyMs: 0 },
    { id: "cache", name: "Redis", state: cacheState, eventsPerSecond: 0, lastEvent: lastEventAt, accumulatedLatencyMs: 0 },
    { id: "database", name: "PostgreSQL", state: commonState, eventsPerSecond: 0, lastEvent: lastEventAt, accumulatedLatencyMs: 0 },
    // The server status describes the upstream provider, not this browser's
    // STOMP transport. The hook replaces this conservative baseline with the
    // actual client connection state.
    { id: "socket", name: "WebSocket", state: "DEGRADED", eventsPerSecond: 0, lastEvent: lastEventAt, accumulatedLatencyMs: 0 },
    { id: "client", name: "React", state: "HEALTHY", eventsPerSecond: 0, lastEvent: checkedAt, accumulatedLatencyMs: 0 },
  ];

  return {
    // REST does not expose the version of the independent system-status topic.
    // A zero baseline lets the first STOMP status (version 1+) win the merge.
    sequence: Math.max(0, sequence),
    throughput,
    latencyP95Ms: numberValue(asRecord(raw).latencyP95Ms),
    lastEventAgeSeconds: freshnessSeconds,
    reconnects24h: numberValue(asRecord(raw).reconnects24h),
    candleCoverage1h: nullableNumber(raw.candleCoverage1h),
    stages: stageNames,
    history: [],
    streams:
      streams.length > 0
        ? streams
        : [
            {
              name: "Market data",
              state: sourceState,
              freshnessSeconds,
              lastEvent: lastEventAt,
              receivedEvents: receivedTotal,
            },
          ],
    quality: [
      { name: "Duplicates", state: "DEGRADED" as const, value: "Unavailable", window: "5 min" },
      { name: "Trade gaps", state: "DEGRADED" as const, value: "Unavailable", window: "5 min" },
      { name: "Missing candles", state: "DEGRADED" as const, value: "Unavailable", window: "1 h" },
      { name: "Reconciliation errors", state: "DEGRADED" as const, value: "Unavailable", window: "5 min" },
    ],
    persistence: [
      { name: "Last confirmed 1m candle", value: "Unavailable", state: "DEGRADED" as const },
      { name: "PostgreSQL write latency (p95)", value: "Unavailable", state: "DEGRADED" as const },
      { name: "Redis availability", value: raw.redisAvailable == null ? "Unknown" : raw.redisAvailable ? "Available" : "Unavailable", state: cacheState },
      { name: "Pending PostgreSQL writes", value: "Unavailable", state: "DEGRADED" as const },
    ],
  };
}

export async function fetchInitialSnapshot(
  symbol: MarketSymbol,
  interval: ChartInterval,
): Promise<MarketSnapshot> {
  const now = Date.now();
  const [rawTicker, rawCandles, rawKpis, rawSystem, ...watchlistResults] = await Promise.all([
    getJson<RawMarketSnapshot>(endpoints.marketSnapshot(symbol)),
    getJson<RawCandle[]>(endpoints.candles(symbol, interval)),
    getJson<RawKpiSnapshot>(endpoints.kpis(symbol)).catch(() => null),
    getJson<RawSystemStatus>(endpoints.systemStatus).catch(() => null),
    ...MARKET_SYMBOLS.map((item) => item === symbol
      ? null
      : getJson<RawMarketSnapshot>(endpoints.marketSnapshot(item)).catch(() => null)),
  ]);

  const provider = rawTicker.provider?.toUpperCase();
  if ((provider !== "BINANCE" && provider !== "DEMO") || rawTicker.symbol !== symbol
    || rawCandles.some((row) => row.provider?.toUpperCase() !== provider
      || row.symbol !== symbol || row.interval !== interval)
    || (rawSystem?.provider && rawSystem.provider.toUpperCase() !== provider)
    || (rawKpis?.provider && rawKpis.provider.toUpperCase() !== provider)) {
    throw new Error("Inconsistent market source. Reloading the snapshot is required.");
  }
  const ticker = tickerFromApi(rawTicker, symbol);
  // REST carries a provider cursor, but no STOMP sequence. Keep them separate.
  const candles = rawCandles.map((candle) => candleFromApi(candle, symbol, interval, 0));
  // Each pair has its own version. A buffered event may predate its REST response.
  const watchlistVersions: MarketSnapshot["watchlistVersions"] = {};
  const watchlistItems: WatchlistItem[] = MARKET_SYMBOLS.flatMap((item, index) => {
    const result = item === symbol ? rawTicker : watchlistResults[index];
    if (result?.provider?.toUpperCase() !== provider || result.symbol !== item) return [];
    watchlistVersions[item] = numberValue(result.version);
    return [{
      symbol: item,
      lastPrice: numberValue(result.lastPrice),
      priceChangePercent24h: numberValue(result.priceChangePercent),
      favorite: item === symbol,
    }];
  });

  const pipeline = rawSystem
    ? pipelineFromApi({ ...rawSystem, provider }, now)
    : pipelineFromApi({ connected: false, state: "DEGRADED", provider }, now);
  return {
    provider,
    sequence: ticker.sequence,
    serverTime: rawTicker.updatedAt,
    ticker,
    candles,
    trades: [],
    watchlist: watchlistItems,
    watchlistVersions,
    // KPI topic owns a separate monotonic version, so REST starts at zero.
    kpis: kpisFromApi(rawKpis, ticker.priceChangePercent24h, now, 0),
    forecast: null,
    pipeline,
  };
}

export async function fetchForecastSnapshot(symbol: MarketSymbol): Promise<ForecastSnapshot> {
  const raw = await getJson<unknown>(endpoints.forecast(symbol));
  const forecast = forecastFromApi(raw, symbol);
  if (!forecast) throw new Error(`Invalid forecast payload for ${symbol}`);
  return forecast;
}
