import { describe, expect, it } from "vitest";
import { createDemoSnapshot } from "../data/demo";
import type { LiveEnvelope, PipelineSnapshot, Ticker, Trade } from "../types/market";
import {
  applyLiveEnvelope,
  boundedAppend,
  mergeForecastBootstrap,
  mergeQueuedEvents,
  preserveEphemeralBuffers,
  stateFromSnapshot,
  withConnectionState,
} from "./liveState";

describe("live state", () => {
  it("keeps buffers bounded", () => {
    expect(boundedAppend([1, 2, 3], 4, 3)).toEqual([2, 3, 4]);
    expect(boundedAppend([1], 2, 0)).toEqual([]);
  });

  it("applies post-snapshot messages using each stream sequence", () => {
    const snapshot = createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    const ticker = {
      ...snapshot.ticker,
      sequence: snapshot.ticker.sequence + 1,
      lastPrice: snapshot.ticker.lastPrice + 10,
    } satisfies Ticker;
    const trade = {
      ...snapshot.trades[0],
      sequence: 2_001,
      tradeId: "new-trade",
    } satisfies Trade;
    const oldTicker = { ...ticker, sequence: snapshot.ticker.sequence - 1, lastPrice: 1 };
    const queued: LiveEnvelope[] = [
      { sequence: ticker.sequence, eventType: "TICKER", emittedAt: "2026-08-31T12:00:02Z", payload: ticker },
      { sequence: oldTicker.sequence, eventType: "TICKER", emittedAt: "2026-08-31T12:00:01Z", payload: oldTicker },
      { sequence: trade.sequence, eventType: "TRADE", emittedAt: "2026-08-31T12:00:03Z", payload: trade },
    ];

    const merged = mergeQueuedEvents(snapshot, queued);
    expect(merged.ticker.lastPrice).toBe(ticker.lastPrice);
    expect(merged.trades[0].tradeId).toBe("new-trade");
    expect(merged.versions.TICKER).toBe(ticker.sequence);
    expect(merged.versions.TRADE).toBe(trade.sequence);
  });

  it("ignores events from another symbol and preserves history on incremental status", () => {
    const snapshot = createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    const initial = stateFromSnapshot({
      ...snapshot,
      pipeline: { ...snapshot.pipeline, sequence: 0, history: [] },
    });
    const foreignTicker: LiveEnvelope = {
      sequence: initial.versions.TICKER + 1,
      eventType: "TICKER",
      symbol: "ETHUSDT",
      emittedAt: "2026-08-31T12:00:01Z",
      payload: { ...snapshot.ticker, symbol: "ETHUSDT" },
    };
    expect(applyLiveEnvelope(initial, foreignTicker)).toBe(initial);

    const pipeline = { ...snapshot.pipeline, sequence: 1, history: [] } satisfies PipelineSnapshot;
    const updated = applyLiveEnvelope(initial, {
      sequence: 1,
      eventType: "PIPELINE",
      emittedAt: "2026-08-31T12:00:02Z",
      payload: pipeline,
    });
    expect(updated.pipeline.history).toHaveLength(1);
    expect(updated.pipeline.history[0]?.throughput).toBe(pipeline.throughput);
  });

  it("updates the watchlist with another symbol ticker without changing the selected market", () => {
    const snapshot = createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    const initial = stateFromSnapshot(snapshot);
    const ethTicker = {
      ...snapshot.ticker,
      sequence: 7,
      symbol: "ETHUSDT",
      lastPrice: 2_900,
      priceChangePercent24h: -1.25,
    } satisfies Ticker;

    const updated = applyLiveEnvelope(initial, {
      sequence: 7,
      eventType: "WATCHLIST",
      symbol: "ETHUSDT",
      emittedAt: "2026-08-31T12:00:01Z",
      payload: ethTicker,
    });

    expect(updated.ticker.symbol).toBe("BTCUSDT");
    expect(updated.watchlist.find((item) => item.symbol === "ETHUSDT"))
      .toMatchObject({ lastPrice: 2_900, priceChangePercent24h: -1.25 });
    expect(updated.watchlistVersions.ETHUSDT).toBe(7);
  });

  it("inserts a reconciled candle in the correct chronological order", () => {
    const snapshot = createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    const missing = { ...snapshot.candles[40], sequence: 3_001 };
    const initial = stateFromSnapshot({
      ...snapshot,
      candles: snapshot.candles.filter((candle) => candle.openTime !== missing.openTime),
    });

    const updated = applyLiveEnvelope(initial, {
      sequence: 3_001,
      eventType: "CANDLE",
      symbol: "BTCUSDT",
      emittedAt: "2026-08-31T12:00:01Z",
      payload: missing,
    });
    const times = updated.candles.map((candle) => new Date(candle.openTime).getTime());

    expect(updated.candles.some((candle) => candle.openTime === missing.openTime)).toBe(true);
    expect(times).toEqual([...times].sort((left, right) => left - right));
  });

  it("compares open candle updates by trade ID and source time before the topic sequence", () => {
    const snapshot = createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    const current = {
      ...snapshot.candles.at(-1)!, sequence: 0, lastTradeId: 42,
      sourceEventTime: "2026-08-31T12:00:05Z", close: 100,
    };
    const update = (sequence: number, lastTradeId: number, second: number, close: number) => ({
      sequence, eventType: "CANDLE" as const,
      emittedAt: "2026-08-31T12:00:06Z",
      payload: {
        ...current, sequence, lastTradeId, close,
        sourceEventTime: new Date(Date.UTC(2026, 7, 31, 12, 0, second)).toISOString(),
      },
    });

    const merged = mergeQueuedEvents({ ...snapshot, candles: [current] }, [
      update(10, 41, 6, 95),
      update(11, 42, 4, 96),
    ]);
    expect(merged.candles).toEqual([current]);
    expect(merged.versions.CANDLE).toBe(11);
    const newer = applyLiveEnvelope(merged, update(12, 43, 7, 102));
    expect(newer.candles[0].close).toBe(102);
  });

  it("does not advance market time with KPI or telemetry events", () => {
    const snapshot = createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    const initial = stateFromSnapshot({
      ...snapshot,
      kpis: { ...snapshot.kpis, sequence: 0 },
      pipeline: { ...snapshot.pipeline, sequence: 0 },
    });
    const originalServerTime = initial.serverTime;
    const afterKpi = applyLiveEnvelope(initial, {
      sequence: 1,
      eventType: "KPI",
      symbol: "BTCUSDT",
      emittedAt: "2026-08-31T12:10:00Z",
      payload: { ...snapshot.kpis, sequence: 1 },
    });
    const afterPipeline = applyLiveEnvelope(afterKpi, {
      sequence: 1,
      eventType: "PIPELINE",
      emittedAt: "2026-08-31T12:10:05Z",
      payload: { ...snapshot.pipeline, sequence: 1, history: [] },
    });

    expect(afterKpi.serverTime).toBe(originalServerTime);
    expect(afterPipeline.serverTime).toBe(originalServerTime);

    const ticker = { ...snapshot.ticker, sequence: snapshot.ticker.sequence + 1 };
    const afterTicker = applyLiveEnvelope(afterPipeline, {
      sequence: ticker.sequence,
      eventType: "TICKER",
      symbol: "BTCUSDT",
      emittedAt: "2026-08-31T12:10:06Z",
      payload: ticker,
    });
    expect(afterTicker.serverTime).toBe("2026-08-31T12:10:06Z");
  });

  it("preserves ephemeral trades and history without preserving stale cursors", () => {
    const snapshot = createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    const previous = stateFromSnapshot(snapshot);
    const fresh = stateFromSnapshot({
      ...snapshot,
      trades: [],
      pipeline: { ...snapshot.pipeline, sequence: 0, history: [] },
    });

    const preserved = preserveEphemeralBuffers(previous, fresh);
    expect(preserved.trades).toEqual(previous.trades);
    expect(preserved.pipeline.history).toEqual(previous.pipeline.history);
    expect(preserved.versions.TRADE).toBe(0);
    expect(preserved.versions.PIPELINE).toBe(0);
  });

  it("derives WebSocket stage health from the client connection", () => {
    const snapshot = createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    const initial = stateFromSnapshot(snapshot);

    const reconnecting = withConnectionState(initial, "RECONNECTING");
    expect(reconnecting.pipeline.stages.find((stage) => stage.id === "socket")?.state)
      .toBe("DEGRADED");

    const offline = withConnectionState(reconnecting, "OFFLINE");
    expect(offline.pipeline.stages.find((stage) => stage.id === "socket")?.state)
      .toBe("DOWN");

    const live = withConnectionState(offline, "LIVE");
    expect(live.pipeline.stages.find((stage) => stage.id === "socket")?.state)
      .toBe("HEALTHY");
  });

  it("resolves REST and STOMP forecast races by generation time while advancing topic versions", () => {
    const snapshot = createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    const initial = stateFromSnapshot({ ...snapshot, forecast: null });
    const liveForecast = {
      ...snapshot.forecast!,
      generatedAt: "2026-08-31T12:00:05Z",
    };

    const live = applyLiveEnvelope(initial, {
      sequence: 1,
      eventType: "FORECAST",
      symbol: "BTCUSDT",
      emittedAt: liveForecast.generatedAt,
      payload: liveForecast,
    });
    expect(live.forecast).toBe(liveForecast);
    expect(live.versions.FORECAST).toBe(1);

    const lateRest = { ...snapshot.forecast!, generatedAt: "2026-08-31T12:00:01Z" };
    expect(mergeForecastBootstrap(live, lateRest)).toBe(live);

    const newerRest = { ...snapshot.forecast!, generatedAt: "2026-08-31T12:00:10Z" };
    const afterRest = mergeForecastBootstrap(live, newerRest);
    expect(afterRest.forecast).toBe(newerRest);
    expect(afterRest.versions.FORECAST).toBe(1);

    const olderStomp = { ...snapshot.forecast!, generatedAt: "2026-08-31T12:00:06Z" };
    const afterOlderStomp = applyLiveEnvelope(afterRest, {
      sequence: 2,
      eventType: "FORECAST",
      symbol: "BTCUSDT",
      emittedAt: "2026-08-31T12:00:06Z",
      payload: olderStomp,
    });
    expect(afterOlderStomp.forecast).toBe(newerRest);
    expect(afterOlderStomp.versions.FORECAST).toBe(2);
  });

  it("never copies simulated buffers, quotes or forecasts to a Binance snapshot", () => {
    const demo = stateFromSnapshot(createDemoSnapshot("BTCUSDT", "1m"));
    const fresh = stateFromSnapshot({
      ...demo, provider: "BINANCE", trades: [], forecast: null,
      pipeline: { ...demo.pipeline, history: [] },
    });
    expect(preserveEphemeralBuffers(demo, fresh)).toBe(fresh);
    expect(mergeForecastBootstrap(fresh, demo.forecast!)).toBe(fresh);
    expect(applyLiveEnvelope(fresh, {
      eventType: "TICKER", sequence: fresh.versions.TICKER + 1, provider: "DEMO",
      emittedAt: demo.serverTime, payload: demo.ticker,
    })).toBe(fresh);
    expect(applyLiveEnvelope(fresh, {
      eventType: "FORECAST", sequence: 5, emittedAt: demo.serverTime, payload: demo.forecast,
    })).toBe(fresh);
  });
});
