import { boundedAppend } from "../lib/liveState";
import type {
  Candle,
  ChartInterval,
  ForecastHorizonMinutes,
  ForecastPoint,
  ForecastSnapshot,
  LiveEnvelope,
  MarketSnapshot,
  MarketSymbol,
  PipelineSnapshot,
  Trade,
  WatchlistItem,
} from "../types/market";

const SYMBOL_META: Record<MarketSymbol, { price: number; volume: number; change: number }> = {
  BTCUSDT: { price: 112_842.71, volume: 38_400_000_000, change: 2.84 },
  ETHUSDT: { price: 2_748.92, volume: 18_920_000_000, change: 3.12 },
  SOLUSDT: { price: 168.34, volume: 4_870_000_000, change: 1.95 },
};

const INTERVAL_MS: Record<ChartInterval, number> = {
  "1m": 60_000,
  "5m": 300_000,
  "15m": 900_000,
  "1h": 3_600_000,
};

const DEMO_FORECAST_DISCLAIMER = "Simulation only. Values are generated locally for interface demonstration; they are not a market forecast or financial advice.";

function hashSeed(value: string): number {
  let hash = 2_166_136_261;
  for (let index = 0; index < value.length; index += 1) {
    hash ^= value.charCodeAt(index);
    hash = Math.imul(hash, 16_777_619);
  }
  return hash >>> 0;
}

function mulberry32(seed: number): () => number {
  return () => {
    let value = (seed += 0x6d2b79f5);
    value = Math.imul(value ^ (value >>> 15), value | 1);
    value ^= value + Math.imul(value ^ (value >>> 7), value | 61);
    return ((value ^ (value >>> 14)) >>> 0) / 4_294_967_296;
  };
}

function createCandles(symbol: MarketSymbol, interval: ChartInterval, now: number): Candle[] {
  const count = 96;
  const intervalMs = INTERVAL_MS[interval];
  const end = Math.floor(now / intervalMs) * intervalMs;
  const random = mulberry32(hashSeed(`${symbol}-${interval}`));
  const base = SYMBOL_META[symbol].price;
  let previous = base * 0.994;

  return Array.from({ length: count }, (_, index) => {
    const wave = Math.sin(index / 5.2) * base * 0.0011;
    const drift = base * 0.00008;
    const noise = (random() - 0.48) * base * 0.00085;
    const open = previous;
    const close = Math.max(base * 0.9, open + wave * 0.16 + drift + noise);
    const wick = base * (0.00024 + random() * 0.00034);
    const openTime = end - (count - 1 - index) * intervalMs;
    previous = close;
    return {
      sequence: index + 1,
      symbol,
      interval,
      openTime: new Date(openTime).toISOString(),
      closeTime: new Date(openTime + intervalMs - 1).toISOString(),
      open,
      high: Math.max(open, close) + wick,
      low: Math.min(open, close) - wick * (0.75 + random() * 0.4),
      close,
      volume: 38 + random() * 210 + (index % 17 === 0 ? 280 : 0),
      closed: index < count - 1,
    };
  });
}

function demoSpread(price: number) {
  const spreadAbsolute = Math.max(0.02, price * 0.000008);
  return { spreadAbsolute, spreadBps: 10_000 * spreadAbsolute / price };
}

function createTrades(symbol: MarketSymbol, price: number, now: number): Trade[] {
  const random = mulberry32(hashSeed(`${symbol}-trades`));
  return Array.from({ length: 18 }, (_, index) => {
    const side = index % 2 === 0 ? "BUY" : "SELL";
    return {
      sequence: 1_000 - index,
      tradeId: `demo-${symbol}-${1_000 - index}`,
      symbol,
      eventTime: new Date(now - index * 850).toISOString(),
      price: price + (side === "BUY" ? 0 : -0.01) + (random() - 0.5) * price * 0.000015,
      quantity: 0.002 + random() * 0.038,
      side,
    };
  });
}

function watchlist(selected: MarketSymbol, selectedPrice: number): WatchlistItem[] {
  return (Object.keys(SYMBOL_META) as MarketSymbol[]).map((symbol) => ({
    symbol,
    lastPrice: symbol === selected ? selectedPrice : SYMBOL_META[symbol].price,
    priceChangePercent24h: SYMBOL_META[symbol].change,
    favorite: symbol === selected,
  }));
}

function rounded(value: number, digits = 2): number {
  const scale = 10 ** digits;
  return Math.round(value * scale) / scale;
}

function demoProbabilities(
  projectedReturnPercent: number,
  stableThresholdPercent: number,
): Pick<ForecastPoint["direction"], "upProbabilityPercent" | "stableProbabilityPercent" | "downProbabilityPercent" | "label"> {
  if (Math.abs(projectedReturnPercent) <= stableThresholdPercent) {
    return {
      upProbabilityPercent: 24,
      stableProbabilityPercent: 52,
      downProbabilityPercent: 24,
      label: "STABLE",
    };
  }
  const leading = Math.min(76, 58 + Math.abs(projectedReturnPercent) * 24);
  const stable = 18;
  const trailing = 100 - leading - stable;
  return projectedReturnPercent > 0
    ? {
        upProbabilityPercent: rounded(leading),
        stableProbabilityPercent: stable,
        downProbabilityPercent: rounded(trailing),
        label: "UP",
      }
    : {
        upProbabilityPercent: rounded(trailing),
        stableProbabilityPercent: stable,
        downProbabilityPercent: rounded(leading),
        label: "DOWN",
      };
}

function createDemoForecastPoint(
  symbol: MarketSymbol,
  referencePrice: number,
  horizonMinutes: ForecastHorizonMinutes,
  now: number,
): ForecastPoint {
  const symbolBias: Record<MarketSymbol, number> = {
    BTCUSDT: 0.14,
    ETHUSDT: 0.19,
    SOLUSDT: -0.12,
  };
  const horizonScale = Math.sqrt(horizonMinutes / 15);
  const projectedReturnPercent = rounded(symbolBias[symbol] * horizonScale, 4);
  const stableThresholdPercent = horizonMinutes === 15 ? 0.1 : 0.2;
  const halfWidthPercent = rounded((horizonMinutes === 15 ? 0.48 : 0.94) + Math.abs(symbolBias[symbol]), 4);
  const lowerReturnPercent = projectedReturnPercent - halfWidthPercent;
  const upperReturnPercent = projectedReturnPercent + halfWidthPercent;
  const probabilities = demoProbabilities(projectedReturnPercent, stableThresholdPercent);

  return {
    horizonMinutes,
    targetTime: new Date(now + horizonMinutes * 60_000).toISOString(),
    selectedModel: "DEMO_SCENARIO",
    projectedPrice: referencePrice * (1 + projectedReturnPercent / 100),
    projectedReturnPercent,
    predictionInterval: {
      confidenceLevelPercent: 80,
      lowerPrice: referencePrice * (1 + lowerReturnPercent / 100),
      upperPrice: referencePrice * (1 + upperReturnPercent / 100),
      lowerReturnPercent,
      upperReturnPercent,
    },
    direction: {
      stableThresholdPercent,
      ...probabilities,
      probabilityBasis: "DEMO_SCENARIO",
    },
    backtest: null,
  };
}

function createDemoForecast(
  symbol: MarketSymbol,
  referencePrice: number,
  candles: readonly Candle[],
  now: number,
): ForecastSnapshot {
  const closedCandles = candles.filter((candle) => candle.closed).length;
  return {
    schemaVersion: 1,
    provider: "DEMO",
    symbol,
    interval: "1m",
    asOf: new Date(now).toISOString(),
    referencePrice,
    status: "READY",
    forecasts: [
      createDemoForecastPoint(symbol, referencePrice, 15, now),
      createDemoForecastPoint(symbol, referencePrice, 60, now),
    ],
    dataQuality: {
      closedCandlesUsed: closedCandles,
      consecutiveCandles: closedCandles,
      coveragePercent: 100,
      latestCandleAgeSeconds: 0,
    },
    generatedAt: new Date(now).toISOString(),
    validUntil: new Date(now + 30_000).toISOString(),
    statusMessage: "Simulation only; no predictive model or historical backtest is running.",
    disclaimer: DEMO_FORECAST_DISCLAIMER,
  };
}

const PIPELINE_SAMPLE_MS = 10_000;
const PIPELINE_POINTS = INTERVAL_MS["1h"] / PIPELINE_SAMPLE_MS + 1;

// The browser generates the local feed. Other stage metrics are simulated,
// but the WebSocket has no connection and therefore no events or latency.
function demoTelemetry(now: number, tick: number, throughput: number, lastEventAgeSeconds: number) {
  const latest = now - lastEventAgeSeconds * 1_000;
  const closedMinute = new Date(now - INTERVAL_MS["1m"]).toISOString().slice(11, 16);
  const stages = [
    ["source", "Simulator", 17, 12],
    ["backend", "Spring Boot", 10, 28],
    ["cache", "Redis", 8, 3],
    ["database", "PostgreSQL", 6, 18],
    ["socket", "WebSocket", 0, 0],
    ["client", "React", 0, 4],
  ] as const;

  return {
    throughput,
    lastEventAgeSeconds,
    stages: stages.map(([id, name, extraEvents, accumulatedLatencyMs], index) => ({
      id,
      name,
      state: id === "socket" ? "DOWN" : "HEALTHY",
      eventsPerSecond: id === "socket" ? 0 : throughput + extraEvents,
      lastEvent: id === "socket" ? null : new Date(latest - (stages.length - 1 - index) * 3).toISOString(),
      accumulatedLatencyMs,
    })),
    streams: [
      { name: "Trades", lagMs: 100, receivedEvents: 1_104_228 },
      { name: "Ticker 24h", lagMs: 0, receivedEvents: 86_312 },
      { name: "1m candles", lagMs: 300, receivedEvents: 16_457 },
    ].map(({ name, lagMs, receivedEvents }) => ({
      name,
      state: "HEALTHY",
      freshnessSeconds: (now - latest + lagMs) / 1_000,
      lastEvent: new Date(latest - lagMs).toISOString(),
      receivedEvents: receivedEvents + tick,
    })),
    persistence: [
      { name: "Last confirmed 1m candle", value: `${closedMinute} (UTC)` },
      { name: "PostgreSQL write latency (p95)", value: "18 ms" },
      { name: "Redis cache hit rate", value: "99.72%" },
      { name: "Pending PostgreSQL writes", value: "0" },
    ].map((metric) => ({ ...metric, state: "HEALTHY" })),
  } satisfies Partial<PipelineSnapshot>;
}

function createPipeline(now: number): PipelineSnapshot {
  const history = Array.from({ length: PIPELINE_POINTS }, (_, index) => {
    const time = now - (PIPELINE_POINTS - 1 - index) * PIPELINE_SAMPLE_MS;
    const pulse = Math.sin(index / 7) * 76 + Math.cos(index / 3.7) * 38;
    const latencyPulse = Math.max(0, Math.sin(index / 9) * 3 + (index === 68 ? 34 : 0));
    return {
      time: new Date(time).toISOString(),
      throughput: 1_360 + pulse + (index % 19 === 0 ? 180 : 0),
      latencyP95Ms: 24 + latencyPulse,
    };
  });

  return {
    sequence: 2_000,
    ...demoTelemetry(now, 0, 1_228, 0.3),
    latencyP95Ms: 86,
    reconnects24h: 0,
    candleCoverage1h: 100,
    history,
    quality: [
      { name: "Duplicates", value: "0 (0.00%)", window: "5 min" },
      { name: "Trade gaps", value: "0", window: "5 min" },
      { name: "Missing candles", value: "0", window: "1 h" },
      { name: "Reconciliation errors", value: "0 (0.00%)", window: "5 min" },
    ].map((metric) => ({ ...metric, state: "HEALTHY" as const })),
  };
}

export function createDemoSnapshot(
  symbol: MarketSymbol,
  interval: ChartInterval,
  now = Date.now(),
): MarketSnapshot {
  const meta = SYMBOL_META[symbol];
  const candles = createCandles(symbol, interval, now);
  const lastCandle = candles[candles.length - 1];
  const price = lastCandle?.close ?? meta.price;
  const pipeline = createPipeline(now);

  return {
    provider: "DEMO",
    sequence: 2_000,
    serverTime: new Date(now).toISOString(),
    ticker: {
      sequence: 2_000,
      symbol,
      eventTime: new Date(now).toISOString(),
      lastPrice: price,
      priceChangePercent24h: meta.change,
      quoteVolume24h: meta.volume,
      highPrice24h: price * 1.018,
      lowPrice24h: price * 0.973,
      bidPrice: price - Math.max(0.01, price * 0.000004),
      askPrice: price + Math.max(0.01, price * 0.000004),
      latencyMs: 86,
    },
    candles,
    trades: createTrades(symbol, price, now),
    watchlist: watchlist(symbol, price),
    watchlistVersions: {},
    kpis: {
      sequence: 2_000,
      return24hPercent: meta.change,
      ...demoSpread(price),
      realizedVolatility1hPercent: 0.72,
      volatilityCoverageComplete: true,
      volatilityAsOf: candles.at(-2)?.closeTime ?? null,
      tradeWindowTruncated: false,
      aggressionImbalance5mPercent: 11.42,
      aggressionNotional5m: 18_234_567.2,
      tradeCount5m: 8_421,
      vwap5m: price * 0.9992,
      computedAt: new Date(now).toISOString(),
    },
    forecast: createDemoForecast(symbol, price, candles, now),
    pipeline,
  };
}

export function startDemoStream(
  symbol: MarketSymbol,
  interval: ChartInterval,
  onEvent: (event: LiveEnvelope) => void,
): () => void {
  const random = mulberry32(hashSeed(`${symbol}-${interval}-live`));
  const initial = createDemoSnapshot(symbol, interval);
  let price = initial.ticker.lastPrice;
  let tickerVersion = 2_000;
  let candleVersion = 2_000;
  let tradeVersion = 2_000;
  let kpiVersion = 2_000;
  let forecastVersion = 2_000;
  let pipelineVersion = 2_000;
  let currentCandle = initial.candles[initial.candles.length - 1];
  let pipelineHistory = initial.pipeline.history;
  let tick = 0;

  const timer = window.setInterval(() => {
    tick += 1;
    const now = new Date();
    const previous = price;
    price = Math.max(price * 0.9, price + (random() - 0.486) * price * 0.00016);
    tickerVersion += 1;
    const ticker = {
      ...initial.ticker,
      sequence: tickerVersion,
      eventTime: now.toISOString(),
      lastPrice: price,
      bidPrice: price - Math.max(0.01, price * 0.000004),
      askPrice: price + Math.max(0.01, price * 0.000004),
      latencyMs: 72 + Math.round(random() * 20),
      priceChangePercent24h: initial.ticker.priceChangePercent24h + (price / previous - 1) * 100,
    };
    onEvent({
      sequence: tickerVersion,
      eventType: "TICKER",
      symbol,
      emittedAt: now.toISOString(),
      payload: ticker,
    });

    tradeVersion += 1;
    const side = price >= previous ? "BUY" : "SELL";
    onEvent({
      sequence: tradeVersion,
      eventType: "TRADE",
      symbol,
      emittedAt: now.toISOString(),
      payload: {
        sequence: tradeVersion,
        tradeId: `demo-${symbol}-${tradeVersion}`,
        symbol,
        eventTime: now.toISOString(),
        price,
        quantity: 0.001 + random() * 0.04,
        side,
      } satisfies Trade,
    });

    const emitCandle = (candle: Candle) => {
      onEvent({
        sequence: candle.sequence,
        eventType: "CANDLE",
        symbol,
        emittedAt: now.toISOString(),
        payload: candle,
      });
    };
    const intervalMs = INTERVAL_MS[interval];
    const nextOpenTime = Math.floor(now.getTime() / intervalMs) * intervalMs;
    const currentOpenTime = new Date(currentCandle.openTime).getTime();
    if (nextOpenTime > currentOpenTime) {
      candleVersion += 1;
      currentCandle = { ...currentCandle, sequence: candleVersion, closed: true };
      emitCandle(currentCandle);

      candleVersion += 1;
      const volume = random() * 8;
      currentCandle = {
        sequence: candleVersion,
        symbol,
        interval,
        openTime: new Date(nextOpenTime).toISOString(),
        closeTime: new Date(nextOpenTime + intervalMs - 1).toISOString(),
        open: previous,
        high: Math.max(previous, price),
        low: Math.min(previous, price),
        close: price,
        volume,
        closed: false,
      };
      emitCandle(currentCandle);
    } else {
      candleVersion += 1;
      currentCandle = {
        ...currentCandle,
        sequence: candleVersion,
        high: Math.max(currentCandle.high, price),
        low: Math.min(currentCandle.low, price),
        close: price,
        volume: currentCandle.volume + random() * 8,
      };
      emitCandle(currentCandle);
    }

    kpiVersion += 1;
    onEvent({
      sequence: kpiVersion,
      eventType: "KPI",
      symbol,
      emittedAt: now.toISOString(),
      payload: {
        ...initial.kpis,
        volatilityAsOf: new Date(nextOpenTime - 1).toISOString(),
        ...demoSpread(price),
        sequence: kpiVersion,
        return24hPercent: ticker.priceChangePercent24h,
        aggressionImbalance5mPercent: Math.max(-100, Math.min(100, 11 + Math.sin(tick / 5) * 9)),
        vwap5m: price * (0.9996 + random() * 0.0004),
        computedAt: now.toISOString(),
      },
    });

    if (tick % 15 === 0) {
      forecastVersion += 1;
      const candles = [...initial.candles.slice(0, -1), currentCandle];
      onEvent({
        sequence: forecastVersion,
        eventType: "FORECAST",
        symbol,
        emittedAt: now.toISOString(),
        payload: createDemoForecast(symbol, price, candles, now.getTime()),
      });
    }

    pipelineVersion += 1;
    const throughput = 1_220 + Math.round(Math.sin(tick / 4) * 28 + random() * 16);
    const lastEventAgeSeconds = rounded(0.2 + random() * 0.4, 1);
    // Sample history at the same cadence as the seeded hour. The live
    // counters below still refresh every second.
    if (now.getTime() - Date.parse(pipelineHistory.at(-1)!.time) >= PIPELINE_SAMPLE_MS) {
      pipelineHistory = boundedAppend(
        pipelineHistory,
        {
          time: now.toISOString(),
          throughput,
          latencyP95Ms: ticker.latencyMs,
        },
        PIPELINE_POINTS,
      );
    }
    const pipeline = {
      ...initial.pipeline,
      sequence: pipelineVersion,
      ...demoTelemetry(now.getTime(), tick, throughput, lastEventAgeSeconds),
      latencyP95Ms: ticker.latencyMs,
      history: pipelineHistory,
    };
    onEvent({
      sequence: pipelineVersion,
      eventType: "PIPELINE",
      emittedAt: now.toISOString(),
      payload: pipeline,
    });
  }, 1_000);

  return () => window.clearInterval(timer);
}
