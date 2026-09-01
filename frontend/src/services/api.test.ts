import { describe, expect, it } from "vitest";
import { pipelineFromApi, tickerFromApi } from "./api";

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

  it("uses the last price as a neutral fallback when the order book is missing", () => {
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

    expect(ticker.bidPrice).toBe(2_500);
    expect(ticker.askPrice).toBe(2_500);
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
