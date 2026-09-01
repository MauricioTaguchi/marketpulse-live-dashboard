import { endpoints, runtimeConfig } from "../config";
import type {
  AnalyticalKpis,
  Candle,
  ChartInterval,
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
  bidPrice?: number;
  askPrice?: number;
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
  version?: number;
  return24hPercent?: number | null;
  spreadAbsolute?: number | null;
  spreadBps?: number | null;
  realizedVolatility1hPercent?: number | null;
  volatilityCoverageComplete?: boolean;
  aggressionImbalance5mPercent?: number | null;
  aggressionNotional5m?: number | null;
  tradeCount5m?: number | null;
  vwap5m?: number | null;
  computedAt?: string;
}

interface RawCandle {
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
}

interface RawSystemStatus {
  provider?: string;
  state?: string;
  connected?: boolean;
  redisAvailable?: boolean;
  lastEventAt?: string;
  checkedAt?: string;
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
  const bidPrice = numberValue(raw.bidPrice, price);
  const askPrice = numberValue(raw.askPrice, price);
  return {
    sequence: numberValue(raw.version),
    symbol,
    eventTime,
    lastPrice: price,
    priceChangePercent24h: numberValue(raw.priceChangePercent),
    quoteVolume24h: numberValue(raw.quoteVolume24h),
    highPrice24h: numberValue(raw.highPrice24h),
    lowPrice24h: numberValue(raw.lowPrice24h),
    bidPrice,
    askPrice,
    latencyMs: Math.max(0, new Date(updatedAt).getTime() - new Date(eventTime).getTime()),
  };
}

export function candleFromApi(
  raw: RawCandle,
  symbol: MarketSymbol,
  interval: ChartInterval,
  sequence = 0,
): Candle {
  return {
    sequence,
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
  return {
    sequence: Math.max(0, sequence),
    return24hPercent: numberValue(raw?.return24hPercent, fallbackReturn24h),
    spreadAbsolute: numberValue(raw?.spreadAbsolute),
    spreadBps: numberValue(raw?.spreadBps),
    realizedVolatility1hPercent: nullableNumber(raw?.realizedVolatility1hPercent),
    volatilityCoverageComplete: Boolean(raw?.volatilityCoverageComplete),
    aggressionImbalance5mPercent: nullableNumber(raw?.aggressionImbalance5mPercent),
    aggressionNotional5m: numberValue(raw?.aggressionNotional5m),
    tradeCount5m: numberValue(raw?.tradeCount5m),
    vwap5m: nullableNumber(raw?.vwap5m),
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
    candleCoverage1h: numberValue(asRecord(raw).candleCoverage1h),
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
      { name: "Redis cache hit rate", value: raw.redisAvailable ? "Available" : "Unavailable", state: cacheState },
      { name: "Pending PostgreSQL writes", value: "Unavailable", state: "DEGRADED" as const },
    ],
  };
}

export async function fetchInitialSnapshot(
  symbol: MarketSymbol,
  interval: ChartInterval,
): Promise<MarketSnapshot> {
  const now = Date.now();
  const symbols: MarketSymbol[] = ["BTCUSDT", "ETHUSDT", "SOLUSDT"];
  const [rawTicker, rawCandles, rawKpis, rawSystem, ...watchlistResults] = await Promise.all([
    getJson<RawMarketSnapshot>(endpoints.marketSnapshot(symbol)),
    getJson<RawCandle[]>(endpoints.candles(symbol, interval)),
    getJson<RawKpiSnapshot>(endpoints.kpis(symbol)).catch(() => null),
    getJson<RawSystemStatus>(endpoints.systemStatus).catch(() => null),
    ...symbols.map((item) => getJson<RawMarketSnapshot>(endpoints.marketSnapshot(item)).catch(() => null)),
  ]);

  const ticker = tickerFromApi(rawTicker, symbol);
  // The candle REST endpoint does not expose the topic version. A zero baseline
  // lets any candle received after the STOMP subscription win the merge.
  const candles = rawCandles.map((candle) => candleFromApi(candle, symbol, interval, 0));
  const watchlistItems: WatchlistItem[] = symbols.flatMap((item, index) => {
    const result = watchlistResults[index];
    if (result) {
      return [{
          symbol: item,
          lastPrice: numberValue(result.lastPrice),
          priceChangePercent24h: numberValue(result.priceChangePercent),
          favorite: item === symbol,
      }];
    }
    if (item === symbol) {
      return [{
        symbol: item,
        lastPrice: ticker.lastPrice,
        priceChangePercent24h: ticker.priceChangePercent24h,
        favorite: true,
      }];
    }
    return [];
  });

  const pipeline = rawSystem
    ? pipelineFromApi(rawSystem, now)
    : pipelineFromApi({ connected: false, state: "DEGRADED" }, now);
  return {
    provider: stringValue(rawTicker.provider, "BINANCE").toUpperCase(),
    sequence: ticker.sequence,
    serverTime: rawTicker.updatedAt,
    ticker,
    candles,
    trades: [],
    watchlist: watchlistItems,
    // KPI topic owns a separate monotonic version, so REST starts at zero.
    kpis: kpisFromApi(rawKpis, ticker.priceChangePercent24h, now, 0),
    pipeline,
  };
}
