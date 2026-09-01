import { Client, ReconnectionTimeMode, type IMessage, type StompSubscription } from "@stomp/stompjs";
import { runtimeConfig, topics } from "../config";
import { candleFromApi, forecastFromApi, kpisFromApi, pipelineFromApi, tickerFromApi } from "./api";
import {
  MARKET_SYMBOLS,
  type ChartInterval,
  type ConnectionState,
  type LiveEnvelope,
  type MarketSymbol,
  type Trade,
} from "../types/market";
/*
 * Runtime messages stay intentionally normalized at this boundary so the
 * rendering state never depends on provider-specific field names.
 */
interface RawEnvelope {
  schemaVersion?: number;
  type?: string;
  symbol?: string;
  version?: number;
  emittedAt?: string;
  data?: unknown;
}

function asRecord(value: unknown): Record<string, unknown> {
  return typeof value === "object" && value !== null ? (value as Record<string, unknown>) : {};
}

function numberValue(value: unknown, fallback = 0): number {
  const parsed = typeof value === "number" ? value : Number(value);
  return Number.isFinite(parsed) ? parsed : fallback;
}

function stringValue(value: unknown, fallback: string): string {
  return typeof value === "string" && value.length > 0 ? value : fallback;
}

function identifierValue(value: unknown, fallback: string): string {
  if (typeof value === "string" && value.length > 0) return value;
  if (typeof value === "number" && Number.isFinite(value)) return String(value);
  return fallback;
}

function normalizeMessage(
  message: IMessage,
  selectedSymbol: MarketSymbol,
  interval: ChartInterval,
): LiveEnvelope | null {
  let raw: RawEnvelope;
  try {
    raw = JSON.parse(message.body) as RawEnvelope;
  } catch {
    return null;
  }
  if (numberValue(raw.schemaVersion, -1) !== 1) return null;

  const emittedAt = stringValue(raw.emittedAt, new Date().toISOString());
  const version = numberValue(raw.version);
  const data = asRecord(raw.data);
  const symbol = (stringValue(raw.symbol, selectedSymbol).toUpperCase() || selectedSymbol) as MarketSymbol;

  switch (raw.type) {
    case "MARKET_SNAPSHOT": {
      const ticker = tickerFromApi({ ...data, version } as never, symbol);
      if (symbol !== selectedSymbol) {
        return {
          sequence: version,
          eventType: "WATCHLIST",
          symbol,
          emittedAt,
          payload: ticker,
        };
      }
      return {
        sequence: version,
        eventType: "TICKER",
        symbol,
        emittedAt,
        payload: ticker,
      };
    }
    case "CANDLE":
      if (stringValue(data.interval, interval) !== interval) return null;
      return {
        sequence: version,
        eventType: "CANDLE",
        symbol,
        emittedAt,
        payload: candleFromApi(data as never, symbol, interval, version),
      };
    case "TRADE": {
      const buyerMaker = Boolean(data.buyerMaker ?? data.isBuyerMaker);
      const side = stringValue(data.side, buyerMaker ? "SELL" : "BUY").toUpperCase() === "SELL" ? "SELL" : "BUY";
      const trade: Trade = {
        sequence: version,
        tradeId: identifierValue(data.tradeId ?? data.id, `${symbol}-${version}`),
        symbol,
        eventTime: stringValue(data.eventTime ?? data.sourceEventTime, emittedAt),
        price: numberValue(data.price),
        quantity: numberValue(data.quantity ?? data.baseQuantity),
        side,
      };
      return { sequence: version, eventType: "TRADE", symbol, emittedAt, payload: trade };
    }
    case "KPI":
      return {
        sequence: version,
        eventType: "KPI",
        symbol,
        emittedAt,
        payload: kpisFromApi(data, numberValue(data.return24hPercent), new Date(emittedAt).getTime(), version),
      };
    case "FORECAST": {
      const forecast = forecastFromApi(data, symbol);
      if (!forecast) return null;
      return {
        sequence: version,
        eventType: "FORECAST",
        symbol,
        emittedAt,
        payload: forecast,
      };
    }
    case "SYSTEM_STATUS":
      return {
        sequence: version || Math.round(new Date(emittedAt).getTime() / 1_000),
        eventType: "PIPELINE",
        emittedAt,
        payload: pipelineFromApi(data, new Date(emittedAt).getTime(), version),
      };
    default:
      return null;
  }
}

export interface LiveClientHandlers {
  onEvent: (event: LiveEnvelope) => void;
  onState: (state: ConnectionState) => void;
  onSubscribed: () => void;
}

export function connectLiveClient(
  symbol: MarketSymbol,
  interval: ChartInterval,
  handlers: LiveClientHandlers,
): () => void {
  let connectedOnce = false;
  let subscriptions: StompSubscription[] = [];
  const client = new Client({
    brokerURL: runtimeConfig.wsUrl,
    connectionTimeout: runtimeConfig.connectionTimeoutMs,
    heartbeatIncoming: 10_000,
    heartbeatOutgoing: 10_000,
    reconnectDelay: 1_000,
    maxReconnectDelay: 30_000,
    reconnectTimeMode: ReconnectionTimeMode.EXPONENTIAL,
    debug: () => undefined,
  });

  const consume = (message: IMessage) => {
    const event = normalizeMessage(message, symbol, interval);
    if (event) handlers.onEvent(event);
  };

  client.beforeConnect = () => {
    handlers.onState(connectedOnce ? "RECONNECTING" : "CONNECTING");
  };
  client.onConnect = () => {
    connectedOnce = true;
    subscriptions.forEach((subscription) => subscription.unsubscribe());
    const readyReceipt = `marketpulse-ready-${Date.now()}`;
    client.watchForReceipt(readyReceipt, handlers.onSubscribed);
    subscriptions = [
      ...MARKET_SYMBOLS.map((marketSymbol) => client.subscribe(topics.snapshot(marketSymbol), consume)),
      client.subscribe(topics.candle(symbol), consume),
      client.subscribe(topics.trades(symbol), consume),
      client.subscribe(topics.kpis(symbol), consume),
      client.subscribe(topics.forecast(symbol), consume),
      client.subscribe(topics.systemStatus, consume, { receipt: readyReceipt }),
    ];
    handlers.onState("LIVE");
  };
  client.onWebSocketClose = () => handlers.onState(connectedOnce ? "RECONNECTING" : "OFFLINE");
  client.onStompError = () => handlers.onState("RECONNECTING");
  client.onWebSocketError = () => handlers.onState(connectedOnce ? "RECONNECTING" : "OFFLINE");
  client.activate();

  return () => {
    subscriptions.forEach((subscription) => subscription.unsubscribe());
    subscriptions = [];
    void client.deactivate();
  };
}
