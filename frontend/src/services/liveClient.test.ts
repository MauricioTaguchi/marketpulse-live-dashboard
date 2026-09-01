import { beforeEach, describe, expect, it, vi } from "vitest";

const stomp = vi.hoisted(() => {
  const callbacks = new Map<string, (message: { body: string }) => void>();
  const subscription = { unsubscribe: vi.fn() };
  const client = {
    beforeConnect: undefined as (() => void) | undefined,
    onConnect: undefined as (() => void) | undefined,
    onWebSocketClose: undefined as (() => void) | undefined,
    onStompError: undefined as (() => void) | undefined,
    onWebSocketError: undefined as (() => void) | undefined,
    activate: vi.fn(),
    deactivate: vi.fn().mockResolvedValue(undefined),
    subscribe: vi.fn((destination: string, callback: (message: { body: string }) => void) => {
      callbacks.set(destination, callback);
      return subscription;
    }),
    watchForReceipt: vi.fn((_receipt: string, callback: () => void) => {
      stomp.receiptCallback = callback;
    }),
  };
  return {
    callbacks,
    client,
    subscription,
    receiptCallback: undefined as (() => void) | undefined,
  };
});

vi.mock("@stomp/stompjs", () => ({
  Client: function Client() {
    return stomp.client;
  },
  ReconnectionTimeMode: { EXPONENTIAL: "EXPONENTIAL" },
}));

import { connectLiveClient } from "./liveClient";

describe("live client", () => {
  beforeEach(() => {
    stomp.callbacks.clear();
    stomp.receiptCallback = undefined;
    vi.clearAllMocks();
  });

  it("confirms subscriptions, updates the watchlist, and preserves a numeric tradeId", () => {
    const onEvent = vi.fn();
    const onSubscribed = vi.fn();
    const disconnect = connectLiveClient("BTCUSDT", "1m", {
      onEvent,
      onState: vi.fn(),
      onSubscribed,
    });

    stomp.client.onConnect?.();
    expect(stomp.client.subscribe).toHaveBeenCalledTimes(7);
    expect(onSubscribed).not.toHaveBeenCalled();
    stomp.receiptCallback?.();
    expect(onSubscribed).toHaveBeenCalledOnce();

    stomp.callbacks.get("/topic/market/ETHUSDT/snapshot")?.({
      body: JSON.stringify({
        schemaVersion: 1,
        type: "MARKET_SNAPSHOT",
        symbol: "ETHUSDT",
        version: 12,
        emittedAt: "2026-08-31T12:00:00Z",
        data: {
          version: 12,
          lastPrice: 2_900,
          bidPrice: 2_899.9,
          askPrice: 2_900.1,
          openPrice24h: 2_800,
          priceChangePercent: 3.57,
          highPrice24h: 2_950,
          lowPrice24h: 2_750,
          quoteVolume24h: 10_000_000,
          sourceEventTime: "2026-08-31T12:00:00Z",
          updatedAt: "2026-08-31T12:00:00.010Z"
        }
      }),
    });
    expect(onEvent).toHaveBeenLastCalledWith(expect.objectContaining({
      eventType: "WATCHLIST",
      symbol: "ETHUSDT",
      sequence: 12,
    }));

    stomp.callbacks.get("/topic/market/BTCUSDT/trades")?.({
      body: JSON.stringify({
        schemaVersion: 1,
        type: "TRADE",
        symbol: "BTCUSDT",
        version: 13,
        emittedAt: "2026-08-31T12:00:01Z",
        data: {
          tradeId: 987654,
          price: 112_000,
          quantity: 0.01,
          buyerMaker: false,
          sourceEventTime: "2026-08-31T12:00:01Z"
        }
      }),
    });
    expect(onEvent.mock.calls.at(-1)?.[0].payload.tradeId).toBe("987654");

    const beforeInvalid = onEvent.mock.calls.length;
    stomp.callbacks.get("/topic/system/status")?.({
      body: JSON.stringify({ schemaVersion: 2, type: "SYSTEM_STATUS", version: 1, data: {} }),
    });
    expect(onEvent).toHaveBeenCalledTimes(beforeInvalid);

    disconnect();
    expect(stomp.client.deactivate).toHaveBeenCalledOnce();
  });
});
