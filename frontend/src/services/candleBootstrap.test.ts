import { afterEach, expect, it, vi } from "vitest";
import { endpoints } from "../config";
import { mergeQueuedEvents } from "../lib/liveState";
import { candleFromApi, fetchInitialSnapshot } from "./api";

afterEach(() => { vi.unstubAllGlobals(); });

it("keeps a closed REST candle when replaying an earlier open update for the same minute", async () => {
  const symbol = "BTCUSDT";
  const interval = "1m";
  const provider = "BINANCE";
  const closed = {
    provider, symbol, interval,
    openTime: "2026-12-17T12:00:00Z",
    closeTime: "2026-12-17T12:00:59.999Z",
    openPrice: 100, highPrice: 110, lowPrice: 90, closePrice: 110,
    baseVolume: 22, closed: true, lastTradeId: 120,
    sourceEventTime: "2026-12-17T12:01:00Z",
  };
  const earlier = {
    ...closed, closePrice: 100, baseVolume: 20, closed: false, lastTradeId: 100,
    sourceEventTime: "2026-12-17T12:00:58Z",
  };
  const ticker = {
    provider, symbol, version: 3, lastPrice: 110,
    sourceEventTime: closed.sourceEventTime,
    updatedAt: "2026-12-17T12:01:00.100Z",
  };
  vi.stubGlobal("fetch", async (url: string) => {
    if (url === endpoints.candles(symbol, interval)) return Response.json([closed]);
    if (url === endpoints.marketSnapshot(symbol)) return Response.json(ticker);
    return new Response(null, { status: 503 });
  });

  const snapshot = await fetchInitialSnapshot(symbol, interval);
  const merged = mergeQueuedEvents(snapshot, [{
    provider, symbol, eventType: "CANDLE", sequence: 17,
    emittedAt: "2026-12-17T12:00:58.100Z",
    payload: candleFromApi(earlier, symbol, interval, 17),
  }]);

  expect(merged.candles).toMatchObject([
    { openTime: closed.openTime, closed: true, close: 110, volume: 22 },
  ]);
  expect(merged.serverTime).toBe(ticker.updatedAt);
});
