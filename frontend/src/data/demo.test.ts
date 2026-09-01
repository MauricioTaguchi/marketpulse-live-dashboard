import { afterEach, describe, expect, it, vi } from "vitest";
import type { Candle, LiveEnvelope } from "../types/market";
import { startDemoStream } from "./demo";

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
});
