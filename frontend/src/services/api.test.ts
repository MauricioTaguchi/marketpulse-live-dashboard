import { afterEach, describe, expect, it, vi } from "vitest";
import { applyLiveEnvelope, mergeQueuedEvents, stateFromSnapshot } from "../lib/liveState";
import { fetchInitialSnapshot, forecastFromApi, pipelineFromApi, tickerFromApi } from "./api";

describe("tickerFromApi", () => {
  it("uses the actual bid and ask provided by the backend", () => {
    const ticker = tickerFromApi({
      symbol: "BTCUSDT",
      version: 42,
      lastPrice: 100,
      bidPrice: 99.97,
      askPrice: 100.04,
      openPrice24h: 95,
      priceChangePercent: 5.26,
      highPrice24h: 102,
      lowPrice24h: 94,
      quoteVolume24h: 1_000_000,
      sourceEventTime: "2026-08-31T12:00:00.000Z",
      updatedAt: "2026-08-31T12:00:00.025Z",
    }, "BTCUSDT");

    expect(ticker.bidPrice).toBe(99.97);
    expect(ticker.askPrice).toBe(100.04);
    expect(ticker.latencyMs).toBe(25);
  });

  it("keeps a missing order book distinct from a real zero spread", () => {
    const ticker = tickerFromApi({
      symbol: "ETHUSDT",
      version: 1,
      lastPrice: 2_500,
      openPrice24h: 2_450,
      priceChangePercent: 2,
      highPrice24h: 2_600,
      lowPrice24h: 2_400,
      quoteVolume24h: 50_000,
      sourceEventTime: "2026-08-31T12:00:00.000Z",
      updatedAt: "2026-08-31T12:00:00.000Z",
    }, "ETHUSDT");

    expect(ticker.lastPrice).toBe(2_500);
    expect(ticker.bidPrice).toBeNull();
    expect(ticker.askPrice).toBeNull();
  });

  it("distinguishes a complete outage from an unavailable coverage measurement", () => {
    expect(pipelineFromApi({ candleCoverage1h: 0 }).candleCoverage1h).toBe(0);
    expect(pipelineFromApi({}).candleCoverage1h).toBeNull();
  });

  it("keeps the REST pipeline at version zero so the first live status can replace it", () => {
    expect(
      pipelineFromApi(
        {
          connected: true,
          checkedAt: "2026-08-31T12:00:00Z",
          lastEventAt: "2026-08-31T11:59:59Z",
        },
        Date.parse("2026-08-31T12:00:00Z"),
      ).sequence,
    ).toBe(0);

    expect(pipelineFromApi({ connected: true }, Date.now(), 7).sequence).toBe(7);
  });

  it("labels a Redis status flag as availability rather than a measured hit rate", () => {
    const pipeline = pipelineFromApi({ connected: true, redisAvailable: true });
    expect(pipeline.persistence).toContainEqual({
      name: "Redis availability", value: "Available", state: "HEALTHY",
    });
  });

  it("does not report a healthy backend or PostgreSQL when the system is degraded", () => {
    const pipeline = pipelineFromApi({
      connected: true,
      state: "DEGRADED",
      redisAvailable: true,
      checkedAt: "2026-08-31T12:00:00Z",
      lastEventAt: "2026-08-31T11:59:59Z",
    }, Date.parse("2026-08-31T12:00:00Z"));

    expect(pipeline.stages.find((stage) => stage.id === "source")?.state).toBe("DEGRADED");
    expect(pipeline.stages.find((stage) => stage.id === "backend")?.state).toBe("DEGRADED");
    expect(pipeline.stages.find((stage) => stage.id === "database")?.state).toBe("DEGRADED");
    expect(pipeline.stages.find((stage) => stage.id === "socket")?.state).toBe("DEGRADED");
  });
});

function validForecastPayload() {
  const point = (horizonMinutes: 15 | 60) => ({
    horizonMinutes,
    targetTime: horizonMinutes === 15 ? "2026-08-31T12:15:00Z" : "2026-08-31T13:00:00Z",
    selectedModel: "EWMA_LOG_RETURN",
    projectedPrice: horizonMinutes === 15 ? "112150.50" : "112260.75",
    projectedReturnPercent: horizonMinutes === 15 ? 0.134 : 0.233,
    predictionInterval: {
      confidenceLevelPercent: 80,
      lowerPrice: 111500,
      upperPrice: 112800,
      lowerReturnPercent: -0.447,
      upperReturnPercent: 0.714,
    },
    direction: {
      stableThresholdPercent: horizonMinutes === 15 ? 0.1 : 0.2,
      upProbabilityPercent: 58,
      stableProbabilityPercent: 24,
      downProbabilityPercent: 18,
      label: "UP",
      probabilityBasis: "EMPIRICAL_RESIDUAL_FREQUENCY",
    },
    backtest: {
      samples: 80,
      maePercent: 0.31,
      rmsePercent: 0.42,
      directionalAccuracyPercent: 56,
      intervalCoveragePercent: 81,
    },
  });
  return {
      schemaVersion: 1,
      provider: "binance",
      symbol: "BTCUSDT",
      interval: "1m",
      status: "READY",
      asOf: "2026-08-31T12:00:00Z",
      referencePrice: "112000.25",
      forecasts: [point(15), point(60)],
      dataQuality: {
        closedCandlesUsed: 180,
        consecutiveCandles: 180,
        coveragePercent: 100,
        latestCandleAgeSeconds: 4,
      },
      generatedAt: "2026-08-31T12:00:02Z",
      validUntil: "2026-08-31T12:02:00Z",
      statusMessage: "Ready",
      disclaimer: "Experimental only",
  };
}

describe("forecastFromApi", () => {
  it("strictly normalizes a complete aggregated forecast", () => {
    const forecast = forecastFromApi(validForecastPayload(), "BTCUSDT");

    expect(forecast).toMatchObject({
      provider: "BINANCE",
      symbol: "BTCUSDT",
      status: "READY",
      referencePrice: 112000.25,
      dataQuality: { closedCandlesUsed: 180 },
      validUntil: "2026-08-31T12:02:00Z",
    });
    expect(forecast?.forecasts).toHaveLength(2);
    expect(forecast?.forecasts[0]).toMatchObject({
      horizonMinutes: 15,
      projectedPrice: 112150.5,
      direction: { label: "UP", upProbabilityPercent: 58 },
      predictionInterval: { confidenceLevelPercent: 80 },
    });
  });

  it("keeps disabled forecasts explicit instead of fabricating forecast points", () => {
    const forecast = forecastFromApi({
      schemaVersion: 1,
      provider: "BINANCE",
      symbol: "ETHUSDT",
      interval: "1m",
      status: "DISABLED",
      asOf: null,
      referencePrice: null,
      forecasts: [],
      dataQuality: {
        closedCandlesUsed: 0,
        consecutiveCandles: 0,
        coveragePercent: 0,
        latestCandleAgeSeconds: 0,
      },
      generatedAt: "2026-08-31T12:00:02Z",
      validUntil: "2026-08-31T12:00:02Z",
      statusMessage: "Forecasting is disabled.",
      disclaimer: "Experimental only",
    }, "ETHUSDT");

    expect(forecast?.status).toBe("DISABLED");
    expect(forecast?.asOf).toBeNull();
    expect(forecast?.referencePrice).toBeNull();
    expect(forecast?.forecasts).toEqual([]);
    expect(forecast?.statusMessage).toBe("Forecasting is disabled.");
  });

  it.each(["STALE_DATA", "INSUFFICIENT_DATA"] as const)(
    "preserves valid market references for %s",
    (status) => {
      const forecast = forecastFromApi({
        ...validForecastPayload(),
        status,
        forecasts: [],
        asOf: "2026-08-31T11:59:00Z",
        referencePrice: 111_950.25,
        statusMessage: status === "STALE_DATA" ? "Latest candle is stale." : "More candles are required.",
      }, "BTCUSDT");

      expect(forecast).toMatchObject({
        status,
        asOf: "2026-08-31T11:59:00Z",
        referencePrice: 111_950.25,
        forecasts: [],
      });
    },
  );

  it("rejects absent or malformed market reference fields", () => {
    const valid = validForecastPayload();
    const { asOf: _asOf, ...withoutAsOf } = valid;
    const { referencePrice: _referencePrice, ...withoutReferencePrice } = valid;
    const invalidPayloads = [
      withoutAsOf,
      withoutReferencePrice,
      { ...valid, asOf: "not-an-instant" },
      { ...valid, referencePrice: "not-a-number" },
      { ...valid, referencePrice: 0 },
    ];

    for (const payload of invalidPayloads) {
      expect(forecastFromApi(payload, "BTCUSDT")).toBeNull();
    }
  });

  it("rejects schema, identity, enum, and completeness violations", () => {
    const invalidPayloads = [
      { ...validForecastPayload(), schemaVersion: 2 },
      { ...validForecastPayload(), symbol: "ETHUSDT" },
      { ...validForecastPayload(), interval: "5m" },
      { ...validForecastPayload(), status: "MAYBE" },
      { ...validForecastPayload(), forecasts: validForecastPayload().forecasts.slice(0, 1) },
      {
        ...validForecastPayload(),
        forecasts: validForecastPayload().forecasts.map((point, index) =>
          index === 0 ? { ...point, selectedModel: "UNKNOWN_MODEL" } : point),
      },
      {
        ...validForecastPayload(),
        forecasts: validForecastPayload().forecasts.map((point, index) =>
          index === 0 ? { ...point, direction: { ...point.direction, label: "BULLISH" } } : point),
      },
      {
        ...validForecastPayload(),
        forecasts: validForecastPayload().forecasts.map((point, index) =>
          index === 0
            ? { ...point, direction: { ...point.direction, probabilityBasis: "MODEL_GUESS" } }
            : point),
      },
      {
        ...validForecastPayload(),
        forecasts: validForecastPayload().forecasts.map((point, index) =>
          index === 0 ? { ...point, projectedPrice: Number.NaN } : point),
      },
    ];

    for (const payload of invalidPayloads) {
      expect(forecastFromApi(payload, "BTCUSDT")).toBeNull();
    }
  });
});

describe("snapshot source", () => {
  afterEach(() => { vi.unstubAllGlobals(); });

  function mockBackend(provider?: string, candleProvider?: string, missingPair?: string) {
    vi.stubGlobal("fetch", vi.fn(async (url: string) => {
      const symbol = url.split("/")[4];
      if (missingPair && symbol === missingPair) throw new Error("Temporary quote outage");
      const version = symbol === "ETHUSDT" ? 12 : 300;
      const data = url.includes("/candles")
        ? [{ provider: candleProvider, symbol, interval: "1m" }]
        : { provider, symbol, version, lastPrice: 120, updatedAt: "2026-08-31T12:00:00Z" };
      return { ok: true, json: async () => data };
    }));
  }

  it("compares buffered prices with the REST version for each pair", async () => {
    mockBackend("DEMO", "DEMO");
    const snapshot = await fetchInitialSnapshot("BTCUSDT", "1m");
    const event = (sequence: number, lastPrice: number) => ({
      provider: "DEMO",
      eventType: "WATCHLIST" as const,
      emittedAt: "2026-08-31T12:00:01Z",
      symbol: "ETHUSDT" as const,
      sequence,
      payload: { ...snapshot.ticker, symbol: "ETHUSDT" as const, sequence, lastPrice },
    });
    const state = mergeQueuedEvents(snapshot, [event(11, 110), event(12, 115)]);
    expect(state.watchlist.find((item) => item.symbol === "ETHUSDT")?.lastPrice).toBe(120);
    const updated = applyLiveEnvelope(state, event(13, 130));
    expect(updated.watchlist.find((item) => item.symbol === "ETHUSDT")?.lastPrice).toBe(130);
    expect(updated.ticker).toEqual(snapshot.ticker);
  });

  it("restores a missing quote in pair order when the stream catches up", async () => {
    mockBackend("DEMO", "DEMO", "ETHUSDT");
    const state = stateFromSnapshot(await fetchInitialSnapshot("BTCUSDT", "1m"));
    expect(state.watchlist.map((item) => item.symbol)).toEqual(["BTCUSDT", "SOLUSDT"]);
    const event = {
      provider: "DEMO",
      eventType: "WATCHLIST" as const,
      symbol: "ETHUSDT" as const,
      sequence: 1,
      emittedAt: "2026-08-31T12:00:01Z",
      payload: { ...state.ticker, symbol: "ETHUSDT" as const, sequence: 1, lastPrice: 2800 },
    };
    expect(applyLiveEnvelope(state, { ...event, provider: "BINANCE" })).toBe(state);
    const updated = applyLiveEnvelope(state, event);
    expect(updated.watchlist.map((item) => item.symbol)).toEqual(["BTCUSDT", "ETHUSDT", "SOLUSDT"]);
    expect(updated.watchlist[1].lastPrice).toBe(2800);
    expect(applyLiveEnvelope(updated, event)).toBe(updated);
  });

  it("accepts a consistently labelled backend demo", async () => {
    mockBackend("DEMO", "DEMO");
    const snapshot = await fetchInitialSnapshot("BTCUSDT", "1m");
    expect(snapshot.provider).toBe("DEMO");
    expect(snapshot.pipeline.stages[0].name).toBe("Simulator");
    expect(snapshot.watchlist.find((row) => row.symbol === "BTCUSDT")?.lastPrice).toBe(snapshot.ticker.lastPrice);
    expect(fetch).toHaveBeenCalledTimes(6);
  });

  it.each([[undefined, "BINANCE"], ["BINANCE", "DEMO"], ["UNKNOWN", "UNKNOWN"]])(
    "rejects provider %s with candle source %s",
    async (provider, candleProvider) => {
      mockBackend(provider, candleProvider);
      await expect(fetchInitialSnapshot("BTCUSDT", "1m")).rejects.toThrow("Inconsistent market source");
    },
  );
});
