import { runtimeConfig } from "../config";
import { MARKET_SYMBOLS } from "../types/market";
import type {
  Candle,
  ConnectionState,
  HealthState,
  LiveDashboardState,
  LiveEnvelope,
  MarketSnapshot,
  PipelineSnapshot,
  Ticker,
  Trade,
  WatchlistItem,
} from "../types/market";

export function boundedAppend<T>(items: readonly T[], item: T, limit: number): T[] {
  if (limit <= 0) return [];
  const start = Math.max(0, items.length - limit + 1);
  return [...items.slice(start), item];
}

export function boundedPrepend<T>(items: readonly T[], item: T, limit: number): T[] {
  if (limit <= 0) return [];
  return [item, ...items.slice(0, limit - 1)];
}

// REST has no STOMP version. Compare provider fields within the same candle
// before falling back to the topic sequence used by the local simulator.
function canReplaceCandle(current: Candle, incoming: Candle): boolean {
  if (current.closed !== incoming.closed) return incoming.closed;
  if (current.lastTradeId !== undefined && incoming.lastTradeId !== undefined
      && current.lastTradeId !== incoming.lastTradeId) {
    return incoming.lastTradeId > current.lastTradeId;
  }
  if (current.sourceEventTime && incoming.sourceEventTime) {
    const elapsed = Date.parse(incoming.sourceEventTime) - Date.parse(current.sourceEventTime);
    if (elapsed !== 0) return elapsed > 0;
  }
  return incoming.sequence > current.sequence;
}

function upsertCandle(candles: Candle[], incoming: Candle): Candle[] {
  const index = candles.findIndex((candle) => candle.openTime === incoming.openTime);
  if (index === -1) {
    if (candles.length >= runtimeConfig.candleLimit
        && Date.parse(incoming.openTime) < Date.parse(candles[0].openTime)) return candles;
    return [...candles, incoming]
      .sort((left, right) => new Date(left.openTime).getTime() - new Date(right.openTime).getTime())
      .slice(-runtimeConfig.candleLimit);
  }
  if (!canReplaceCandle(candles[index], incoming)) return candles;
  const next = [...candles];
  next[index] = incoming;
  return next;
}

export function stateFromSnapshot(snapshot: MarketSnapshot): LiveDashboardState {
  return {
    ...snapshot,
    connection: "LIVE",
    dataMode: snapshot.provider.toUpperCase() === "DEMO" ? "DEMO" : "LIVE",
    versions: {
      TICKER: snapshot.ticker.sequence,
      CANDLE: snapshot.candles.reduce((max, candle) => Math.max(max, candle.sequence), 0),
      TRADE: snapshot.trades.reduce((max, trade) => Math.max(max, trade.sequence), 0),
      WATCHLIST: snapshot.sequence,
      KPI: snapshot.kpis.sequence,
      FORECAST: 0,
      PIPELINE: snapshot.pipeline.sequence,
    },
  };
}

function socketHealth(connection: ConnectionState): HealthState {
  if (connection === "LIVE") return "HEALTHY";
  if (connection === "OFFLINE" || connection === "DEMO") return "DOWN";
  return "DEGRADED";
}

function pipelineForConnection(
  pipeline: PipelineSnapshot,
  connection: ConnectionState,
): PipelineSnapshot {
  const state = socketHealth(connection);
  let changed = false;
  const stages = pipeline.stages.map((stage) => {
    if (stage.id !== "socket" || stage.state === state) return stage;
    changed = true;
    return { ...stage, state };
  });
  return changed ? { ...pipeline, stages } : pipeline;
}

export function withConnectionState(
  state: LiveDashboardState,
  connection: ConnectionState,
): LiveDashboardState {
  const pipeline = pipelineForConnection(state.pipeline, connection);
  if (state.connection === connection && pipeline === state.pipeline) return state;
  return { ...state, connection, pipeline };
}

export function preserveEphemeralBuffers(
  previous: LiveDashboardState,
  next: LiveDashboardState,
): LiveDashboardState {
  if (previous.ticker.symbol !== next.ticker.symbol || previous.provider !== next.provider) return next;

  const seenTrades = new Set<string>();
  const trades = [...next.trades, ...previous.trades]
    .sort((left, right) => {
      const byTime = new Date(right.eventTime).getTime() - new Date(left.eventTime).getTime();
      return byTime || right.sequence - left.sequence;
    })
    .filter((trade) => {
      const key = `${trade.tradeId}:${trade.eventTime}`;
      if (seenTrades.has(key)) return false;
      seenTrades.add(key);
      return true;
    })
    .slice(0, runtimeConfig.tradeLimit);

  const historyByTime = new Map(
    [...previous.pipeline.history, ...next.pipeline.history].map((point) => [point.time, point]),
  );
  const history = [...historyByTime.values()]
    .sort((left, right) => new Date(left.time).getTime() - new Date(right.time).getTime())
    .slice(-runtimeConfig.pipelineHistoryLimit);

  return {
    ...next,
    trades,
    forecast: next.forecast ?? previous.forecast,
    pipeline: { ...next.pipeline, history },
  };
}

export function mergeForecastBootstrap(
  state: LiveDashboardState,
  forecast: NonNullable<LiveDashboardState["forecast"]>,
): LiveDashboardState {
  if (forecast.symbol !== state.ticker.symbol || forecast.provider !== state.provider) return state;
  const currentGeneratedAt = state.forecast ? Date.parse(state.forecast.generatedAt) : Number.NEGATIVE_INFINITY;
  if (Date.parse(forecast.generatedAt) <= currentGeneratedAt) return state;
  return { ...state, forecast };
}

function updateWatchlist(rows: WatchlistItem[], ticker: Ticker): WatchlistItem[] {
  const { symbol, lastPrice, priceChangePercent24h } = ticker;
  const index = rows.findIndex((item) => item.symbol === symbol);
  const next = [...rows];
  if (index >= 0) {
    next[index] = { ...rows[index], lastPrice, priceChangePercent24h };
  } else {
    // A secondary pair can miss the initial REST load while its stream is healthy.
    next.push({ symbol, lastPrice, priceChangePercent24h, favorite: false });
    next.sort((a, b) => MARKET_SYMBOLS.indexOf(a.symbol) - MARKET_SYMBOLS.indexOf(b.symbol));
  }
  return next;
}

export function applyLiveEnvelope(
  state: LiveDashboardState,
  envelope: LiveEnvelope,
): LiveDashboardState {
  if (envelope.provider && envelope.provider !== state.provider) return state;
  if (envelope.eventType === "WATCHLIST") {
    const ticker = envelope.payload as Ticker;
    const symbol = envelope.symbol ?? ticker.symbol;
    if (!MARKET_SYMBOLS.includes(symbol) || ticker.symbol !== symbol || symbol === state.ticker.symbol) return state;
    if (envelope.sequence <= (state.watchlistVersions[symbol] ?? 0)) return state;
    return {
      ...state,
      watchlist: updateWatchlist(state.watchlist, ticker),
      versions: {
        ...state.versions,
        WATCHLIST: Math.max(state.versions.WATCHLIST, envelope.sequence),
      },
      watchlistVersions: {
        ...state.watchlistVersions,
        [symbol]: envelope.sequence,
      },
    };
  }
  if (envelope.symbol && envelope.symbol !== state.ticker.symbol) return state;
  if (envelope.eventType === "FORECAST") {
    if (envelope.sequence <= state.versions.FORECAST) return state;
    const incoming = envelope.payload as LiveDashboardState["forecast"];
    if (incoming && incoming.provider !== state.provider) return state;
    const currentGeneratedAt = state.forecast ? Date.parse(state.forecast.generatedAt) : Number.NEGATIVE_INFINITY;
    const incomingGeneratedAt = incoming ? Date.parse(incoming.generatedAt) : Number.NEGATIVE_INFINITY;
    return {
      ...state,
      sequence: Math.max(state.sequence, envelope.sequence),
      forecast: incomingGeneratedAt > currentGeneratedAt ? incoming : state.forecast,
      versions: { ...state.versions, FORECAST: envelope.sequence },
    };
  }
  if (envelope.sequence <= state.versions[envelope.eventType]) return state;

  const advancesMarketTime = ["TICKER", "CANDLE", "TRADE"].includes(
    envelope.eventType,
  );
  const base = {
    ...state,
    sequence: Math.max(state.sequence, envelope.sequence),
    serverTime: advancesMarketTime && Date.parse(envelope.emittedAt) > Date.parse(state.serverTime)
      ? envelope.emittedAt : state.serverTime,
    versions: {
      ...state.versions,
      [envelope.eventType]: envelope.sequence,
    },
  };

  switch (envelope.eventType) {
    case "TICKER": {
      const ticker = envelope.payload as Ticker;
      if (ticker.symbol !== state.ticker.symbol) return state;
      return { ...base, ticker, watchlist: updateWatchlist(state.watchlist, ticker) };
    }
    case "CANDLE": {
      const candle = envelope.payload as Candle;
      if (candle.symbol !== state.ticker.symbol) return state;
      const candles = upsertCandle(state.candles, candle);
      if (candles === state.candles) return { ...state, versions: base.versions };
      return { ...base, candles };
    }
    case "TRADE": {
      const trade = envelope.payload as Trade;
      if (trade.symbol !== state.ticker.symbol) return state;
      if (state.trades.some((item) => item.tradeId === trade.tradeId && item.eventTime === trade.eventTime)) {
        return { ...state, versions: base.versions };
      }
      return { ...base, trades: boundedPrepend(state.trades, trade, runtimeConfig.tradeLimit) };
    }
    case "KPI":
      return { ...base, kpis: envelope.payload as LiveDashboardState["kpis"] };
    case "PIPELINE": {
      const incoming = envelope.payload as PipelineSnapshot;
      const history = incoming.history.length > 0
        ? incoming.history
        : boundedAppend(
            state.pipeline.history,
            {
              time: envelope.emittedAt,
              throughput: incoming.throughput,
              latencyP95Ms: incoming.latencyP95Ms,
            },
            runtimeConfig.pipelineHistoryLimit,
          );
      return {
        ...base,
        pipeline: pipelineForConnection({ ...incoming, history }, state.connection),
      };
    }
    default:
      return state;
  }
}

export function mergeQueuedEvents(
  snapshot: MarketSnapshot,
  queued: readonly LiveEnvelope[],
): LiveDashboardState {
  const ordered = [...queued].sort((left, right) =>
    Date.parse(left.emittedAt) - Date.parse(right.emittedAt) || left.sequence - right.sequence,
  );
  return ordered.reduce(applyLiveEnvelope, stateFromSnapshot(snapshot));
}
