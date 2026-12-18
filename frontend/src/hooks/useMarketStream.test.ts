import { act, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { runtimeConfig } from "../config";
import { createDemoSnapshot } from "../data/demo";
import type { LiveClientHandlers } from "../services/liveClient";
import type { LiveEnvelope, MarketSnapshot, PipelineSnapshot, Ticker, Trade } from "../types/market";

const liveMocks = vi.hoisted(() => ({
  handlers: null as LiveClientHandlers | null,
  connect: vi.fn(),
  disconnect: vi.fn(),
  fetchSnapshot: vi.fn(),
  fetchForecast: vi.fn(),
}));

vi.mock("../services/liveClient", () => ({
  connectLiveClient: (_symbol: string, _interval: string, handlers: LiveClientHandlers) => {
    liveMocks.connect();
    liveMocks.handlers = handlers;
    return liveMocks.disconnect;
  },
}));

vi.mock("../services/api", () => ({
  fetchInitialSnapshot: liveMocks.fetchSnapshot,
  fetchForecastSnapshot: liveMocks.fetchForecast,
}));

import { useMarketStream } from "./useMarketStream";

const NOW = Date.UTC(2026, 7, 31, 12);

function remoteSnapshot(): MarketSnapshot {
  const snapshot = createDemoSnapshot("BTCUSDT", "1m", NOW);
  return {
    ...snapshot,
    provider: "BINANCE",
    trades: [],
    pipeline: { ...snapshot.pipeline, sequence: 0, history: [] },
    kpis: { ...snapshot.kpis, sequence: 0 },
  };
}

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((resolvePromise, rejectPromise) => {
    resolve = resolvePromise;
    reject = rejectPromise;
  });
  return { promise, resolve, reject };
}

describe("useMarketStream", () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    liveMocks.handlers = null;
    liveMocks.connect.mockClear();
    liveMocks.disconnect.mockClear();
    liveMocks.fetchSnapshot.mockReset();
    liveMocks.fetchSnapshot.mockResolvedValue(remoteSnapshot());
    liveMocks.fetchForecast.mockReset();
    liveMocks.fetchForecast.mockResolvedValue({
      ...createDemoSnapshot("BTCUSDT", "1m", NOW).forecast!,
      provider: "BINANCE",
    });
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it("cancels the connection fallback once the STOMP subscription is ready", async () => {
    const { result, unmount } = renderHook(() => useMarketStream("BTCUSDT", "1m"));

    await act(async () => {
      liveMocks.handlers?.onSubscribed();
      await Promise.resolve();
    });
    expect(result.current.dataMode).toBe("LIVE");

    act(() => vi.advanceTimersByTime(6_000));
    expect(result.current.dataMode).toBe("LIVE");
    expect(liveMocks.disconnect).not.toHaveBeenCalled();

    unmount();
  });

  it("returns from STALE to LIVE as soon as a new market event arrives", async () => {
    const { result, unmount } = renderHook(() => useMarketStream("BTCUSDT", "1m"));
    await act(async () => {
      liveMocks.handlers?.onSubscribed();
      await Promise.resolve();
    });

    act(() => vi.advanceTimersByTime(runtimeConfig.staleAfterMs + 1_000));
    expect(result.current.connection).toBe("STALE");

    const ticker = {
      ...remoteSnapshot().ticker,
      sequence: remoteSnapshot().ticker.sequence + 1,
    } satisfies Ticker;
    act(() => liveMocks.handlers?.onEvent({
      sequence: ticker.sequence,
      eventType: "TICKER",
      symbol: "BTCUSDT",
      emittedAt: "2026-08-31T12:00:08Z",
      payload: ticker,
    }));
    expect(result.current.connection).toBe("LIVE");

    unmount();
  });

  it("does not let duplicates, older versions or another market reset the freshness timer", async () => {
    const { result, unmount } = renderHook(() => useMarketStream("BTCUSDT", "1m"));
    await act(async () => liveMocks.handlers?.onSubscribed());
    const ticker = result.current.ticker;
    const replay: LiveEnvelope = {
      sequence: ticker.sequence, eventType: "TICKER", symbol: "BTCUSDT", provider: "BINANCE",
      emittedAt: ticker.eventTime, payload: ticker,
    };
    act(() => {
      vi.advanceTimersByTime(5_000);
      liveMocks.handlers?.onEvent(replay);
      vi.advanceTimersByTime(3_000);
    });
    expect(result.current.connection).toBe("STALE");
    for (const event of [
      replay,
      { ...replay, sequence: ticker.sequence - 1 },
      { ...replay, symbol: "ETHUSDT" as const, sequence: ticker.sequence + 1 },
      { ...replay, provider: "DEMO", sequence: ticker.sequence + 1 },
    ]) {
      act(() => liveMocks.handlers?.onEvent(event));
      expect(result.current.connection).toBe("STALE");
      expect(result.current.ticker).toBe(ticker);
    }
    unmount();
  });

  it("ignores a late failure from a stale bootstrap", async () => {
    const first = deferred<MarketSnapshot>();
    const second = deferred<MarketSnapshot>();
    liveMocks.fetchSnapshot
      .mockReset()
      .mockReturnValueOnce(first.promise)
      .mockReturnValueOnce(second.promise);
    const { result, unmount } = renderHook(() => useMarketStream("BTCUSDT", "1m"));

    act(() => liveMocks.handlers?.onSubscribed());
    act(() => liveMocks.handlers?.onSubscribed());
    await act(async () => {
      second.resolve(remoteSnapshot());
      await second.promise;
    });
    expect(result.current.connection).toBe("LIVE");

    await act(async () => {
      first.reject(new Error("stale response"));
      await first.promise.catch(() => undefined);
    });
    expect(result.current.connection).toBe("LIVE");
    expect(result.current.dataMode).toBe("LIVE");
    expect(liveMocks.disconnect).not.toHaveBeenCalled();

    unmount();
  });

  it("preserves trades and pipeline history when refreshing the snapshot", async () => {
    const snapshot = remoteSnapshot();
    const { result, unmount } = renderHook(() => useMarketStream("BTCUSDT", "1m"));
    await act(async () => {
      liveMocks.handlers?.onSubscribed();
      await Promise.resolve();
    });

    const trade = {
      sequence: 1,
      tradeId: "live-trade",
      symbol: "BTCUSDT",
      eventTime: "2026-08-31T12:00:01Z",
      price: snapshot.ticker.lastPrice,
      quantity: 0.01,
      side: "BUY",
    } satisfies Trade;
    const pipeline = {
      ...snapshot.pipeline,
      sequence: 1,
      history: [],
    } satisfies PipelineSnapshot;
    act(() => {
      liveMocks.handlers?.onEvent({
        sequence: 1,
        eventType: "TRADE",
        symbol: "BTCUSDT",
        emittedAt: trade.eventTime,
        payload: trade,
      });
      liveMocks.handlers?.onEvent({
        sequence: 1,
        eventType: "PIPELINE",
        emittedAt: "2026-08-31T12:00:02Z",
        payload: pipeline,
      });
      vi.advanceTimersByTime(120);
    });
    expect(result.current.trades[0]?.tradeId).toBe("live-trade");
    expect(result.current.pipeline.history).toHaveLength(1);

    await act(async () => {
      liveMocks.handlers?.onState("RECONNECTING");
      liveMocks.handlers?.onSubscribed();
      await Promise.resolve();
    });
    expect(result.current.connection).toBe("LIVE");
    expect(result.current.trades.some((item) => item.tradeId === "live-trade")).toBe(true);
    expect(result.current.pipeline.history.some((point) => point.time === "2026-08-31T12:00:02Z"))
      .toBe(true);

    unmount();
  });

  it("keeps demo mode explicit and recovers without recreating the STOMP client", async () => {
    liveMocks.fetchSnapshot
      .mockReset()
      .mockRejectedValueOnce(new Error("API unavailable"))
      .mockResolvedValueOnce(remoteSnapshot());
    const { result, unmount } = renderHook(() => useMarketStream("BTCUSDT", "1m"));

    await act(async () => {
      liveMocks.handlers?.onSubscribed();
      await Promise.resolve();
    });
    expect(result.current.connection).toBe("DEMO");
    expect(result.current.dataMode).toBe("DEMO");
    expect(liveMocks.disconnect).not.toHaveBeenCalled();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(runtimeConfig.demoRecoveryRetryMs);
    });
    expect(result.current.connection).toBe("LIVE");
    expect(result.current.dataMode).toBe("LIVE");
    expect(liveMocks.connect).toHaveBeenCalledTimes(1);
    expect(liveMocks.disconnect).not.toHaveBeenCalled();

    unmount();
  });

  it("keeps the market stream live when the optional forecast bootstrap fails", async () => {
    liveMocks.fetchForecast.mockRejectedValueOnce(new Error("forecast disabled"));
    const { result, unmount } = renderHook(() => useMarketStream("BTCUSDT", "1m"));

    await act(async () => {
      liveMocks.handlers?.onSubscribed();
      await Promise.resolve();
    });

    expect(result.current.connection).toBe("LIVE");
    expect(result.current.dataMode).toBe("LIVE");
    expect(liveMocks.disconnect).not.toHaveBeenCalled();

    unmount();
  });

  it("disconnects in local-only mode and ignores a pending response until explicitly reconnected", async () => {
    const pending = deferred<MarketSnapshot>();
    liveMocks.fetchSnapshot.mockReturnValueOnce(pending.promise);
    const { result, rerender, unmount } = renderHook(
      (localOnly: boolean) => useMarketStream("BTCUSDT", "1m", localOnly),
      { initialProps: false },
    );
    act(() => liveMocks.handlers?.onSubscribed());
    rerender(true);
    expect(liveMocks.disconnect).toHaveBeenCalledOnce();
    await act(async () => {
      pending.resolve(remoteSnapshot());
      await vi.advanceTimersByTimeAsync(runtimeConfig.demoRecoveryRetryMs * 2);
    });
    expect(result.current.dataMode).toBe("DEMO");
    expect(liveMocks.connect).toHaveBeenCalledOnce();
    expect(liveMocks.fetchSnapshot).toHaveBeenCalledOnce();
    rerender(false);
    await act(async () => liveMocks.handlers?.onSubscribed());
    expect(result.current.dataMode).toBe("LIVE");
    expect(liveMocks.connect).toHaveBeenCalledTimes(2);
    unmount();
  });

  it("falls back if the socket drops during initial loading, even across repeated retries", async () => {
    const pending = deferred<MarketSnapshot>();
    liveMocks.fetchSnapshot.mockReturnValueOnce(pending.promise);
    const { result, unmount } = renderHook(() => useMarketStream("BTCUSDT", "1m"));
    act(() => {
      liveMocks.handlers?.onSubscribed();
      liveMocks.handlers?.onState("RECONNECTING");
      vi.advanceTimersByTime(2_000);
      liveMocks.handlers?.onState("RECONNECTING");
      vi.advanceTimersByTime(4_000);
    });
    expect(result.current.connection).toBe("DEMO");
    await act(async () => liveMocks.handlers?.onSubscribed());
    expect(result.current.connection).toBe("LIVE");
    unmount();
  });
});
