import { afterEach, describe, expect, it, vi } from "vitest";
import type { Candle, LiveEnvelope, PipelineSnapshot } from "../types/market";
import { createDemoSnapshot, startDemoStream } from "./demo";

describe("demo stream", () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  it("closes the previous candle and opens another when the interval rolls over", () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date("2026-08-31T12:00:59.500Z"));
    const events: LiveEnvelope[] = [];
    const stop = startDemoStream("BTCUSDT", "1m", (event) => events.push(event));

    vi.advanceTimersByTime(1_000);
    stop();

    const candles = events
      .filter((event) => event.eventType === "CANDLE")
      .map((event) => event.payload as Candle);
    expect(candles).toHaveLength(2);
    expect(candles[0]).toMatchObject({
      openTime: "2026-08-31T12:00:00.000Z",
      closed: true,
    });
    expect(candles[1]).toMatchObject({
      openTime: "2026-08-31T12:01:00.000Z",
      closeTime: "2026-08-31T12:01:59.999Z",
      closed: false,
    });
    expect(candles[1]?.sequence).toBeGreaterThan(candles[0]?.sequence ?? 0);
  });

  it("keeps the local WebSocket idle and advances simulated telemetry across midnight UTC", () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date("2026-08-31T23:59:59.500Z"));
    const initial = createDemoSnapshot("BTCUSDT", "1m").pipeline;
    let current = initial;
    const stop = startDemoStream("BTCUSDT", "1m", (event) => {
      if (event.eventType === "PIPELINE") current = event.payload as PipelineSnapshot;
    });

    function checkClock(pipeline: PipelineSnapshot, closedMinute: string) {
      expect(pipeline.persistence.find((metric) => metric.name === "Last confirmed 1m candle")?.value)
        .toBe(closedMinute);
      expect(pipeline.stages.find((stage) => stage.id === "socket")).toMatchObject({
        state: "DOWN", eventsPerSecond: 0, accumulatedLatencyMs: 0, lastEvent: null,
      });
      const latest = Date.now() - pipeline.lastEventAgeSeconds * 1_000;
      expect(Date.parse(pipeline.stages.at(-1)!.lastEvent!)).toBe(latest);
      expect(Math.max(...pipeline.streams.map((stream) => Date.parse(stream.lastEvent)))).toBe(latest);
      for (const stream of pipeline.streams) {
        expect(Date.now() - Date.parse(stream.lastEvent)).toBe(stream.freshnessSeconds * 1_000);
      }
      for (const stage of pipeline.stages) {
        if (stage.lastEvent !== null) expect(Date.parse(stage.lastEvent)).toBeLessThanOrEqual(Date.now());
      }
    }

    checkClock(initial, "23:58 (UTC)");
    vi.advanceTimersByTime(1_000);
    checkClock(current, "23:59 (UTC)");
    vi.advanceTimersByTime(60_000);
    stop();
    checkClock(current, "00:00 (UTC)");
    current.streams.forEach((stream, index) => {
      expect(stream.receivedEvents).toBeGreaterThan(initial.streams[index].receivedEvents);
    });
  });

  it("retains an hour of pipeline history through a full rollover", () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date("2026-08-31T12:00:00Z"));
    let history: PipelineSnapshot["history"] = [];
    const stop = startDemoStream("BTCUSDT", "1m", (event) => {
      if (event.eventType === "PIPELINE") history = (event.payload as PipelineSnapshot).history;
    });
    for (const elapsed of [360_000, 3_600_000]) {
      vi.advanceTimersByTime(elapsed);
      expect(history).toHaveLength(361);
      expect(Date.parse(history[0].time)).toBe(Date.now() - 3_600_000);
      expect(Date.parse(history.at(-1)!.time)).toBe(Date.now());
    }
    stop();
  });

  it("uses the selected market price consistently in the watchlist", () => {
    const snapshot = createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    expect(snapshot.watchlist.find((row) => row.symbol === snapshot.ticker.symbol)?.lastPrice)
      .toBe(snapshot.ticker.lastPrice);
  });

  it("converts the simulated order book spread to basis points for lower-priced pairs", () => {
    const { ticker, kpis } = createDemoSnapshot("SOLUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    const spread = ticker.askPrice! - ticker.bidPrice!;
    expect(kpis.spreadAbsolute).toBeCloseTo(spread, 8);
    expect(kpis.spreadBps).toBeCloseTo(10_000 * spread / ticker.lastPrice, 8);
  });

  it("creates deterministic bounded forecasts for both supported horizons", () => {
    const snapshot = createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12));
    expect(snapshot.forecast?.status).toBe("READY");
    expect(snapshot.forecast?.forecasts.map((point) => point.horizonMinutes)).toEqual([15, 60]);

    for (const point of snapshot.forecast?.forecasts ?? []) {
      expect(point.selectedModel).toBe("DEMO_SCENARIO");
      expect(point.direction.probabilityBasis).toBe("DEMO_SCENARIO");
      expect(point.backtest).toBeNull();
      expect(point.predictionInterval.confidenceLevelPercent).toBe(80);
      expect(point.predictionInterval.lowerPrice).toBeLessThanOrEqual(point.projectedPrice);
      expect(point.predictionInterval.upperPrice).toBeGreaterThanOrEqual(point.projectedPrice);
      expect(
        point.direction.upProbabilityPercent
          + point.direction.stableProbabilityPercent
          + point.direction.downProbabilityPercent,
      ).toBeCloseTo(100, 5);
    }
  });
});
