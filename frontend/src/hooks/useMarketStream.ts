import { useEffect, useRef, useState } from "react";
import { runtimeConfig } from "../config";
import { createDemoSnapshot, startDemoStream } from "../data/demo";
import {
  applyLiveEnvelope,
  mergeForecastBootstrap,
  mergeQueuedEvents,
  preserveEphemeralBuffers,
  stateFromSnapshot,
  withConnectionState,
} from "../lib/liveState";
import { fetchForecastSnapshot, fetchInitialSnapshot } from "../services/api";
import { connectLiveClient } from "../services/liveClient";
import type {
  ChartInterval,
  ConnectionState,
  LiveDashboardState,
  LiveEnvelope,
  MarketSymbol,
} from "../types/market";

function seedState(symbol: MarketSymbol, interval: ChartInterval): LiveDashboardState {
  return withConnectionState({
    ...stateFromSnapshot(createDemoSnapshot(symbol, interval)),
    dataMode: "DEMO",
  }, "CONNECTING");
}

export function useMarketStream(
  symbol: MarketSymbol,
  interval: ChartInterval,
  localOnly = false,
): LiveDashboardState {
  const forceDemo = localOnly || runtimeConfig.forceDemo;
  const [state, setState] = useState<LiveDashboardState>(() => seedState(symbol, interval));
  const queueRef = useRef<LiveEnvelope[]>([]);
  const snapshotReadyRef = useRef(false);
  const lastMessageAtRef = useRef(Date.now());
  const stateRef = useRef(state);
  stateRef.current = state;

  // Only a market update accepted by the reducer refreshes the watchdog.
  // A replay, telemetry or an update for another pair can leave the feed stale.
  useEffect(() => {
    if (!snapshotReadyRef.current) return;
    lastMessageAtRef.current = Date.now();
    if (stateRef.current.connection === "STALE") {
      setState((current) =>
        current.connection === "STALE" ? withConnectionState(current, "LIVE") : current,
      );
    }
  }, [state.ticker, state.candles, state.trades]);

  useEffect(() => {
    let active = true;
    let usingDemo = false;
    let transportReady = false;
    let hasRemoteSnapshot = false;
    let stopDemo: (() => void) | undefined;
    let disconnect: (() => void) | undefined;
    let connectionTimer: number | undefined;
    let recoveryTimer: number | undefined;
    let loadGeneration = 0;
    let preservedRemoteState: LiveDashboardState | null = null;
    queueRef.current = [];
    snapshotReadyRef.current = false;
    lastMessageAtRef.current = Date.now();
    setState(seedState(symbol, interval));

    function flush() {
      if (!active || usingDemo || !snapshotReadyRef.current || queueRef.current.length === 0) return;
      const batch = queueRef.current.splice(0);
      setState((current) => batch.reduce(applyLiveEnvelope, current));
    }

    const pushLiveEvent = (event: LiveEnvelope) => {
      if (!active) return;
      const queue = queueRef.current;
      queue.push(event);
      if (queue.length > runtimeConfig.liveQueueLimit) {
        queue.splice(0, queue.length - runtimeConfig.liveQueueLimit);
      }
      if (stateRef.current.connection === "STALE") flush();
    };

    const pushDemoEvent = (event: LiveEnvelope) => {
      if (!active || !usingDemo) return;
      setState((current) => applyLiveEnvelope(current, event));
    };

    function clearRecoveryTimer() {
      if (recoveryTimer !== undefined) window.clearTimeout(recoveryTimer);
      recoveryTimer = undefined;
    }

    function scheduleRecovery() {
      if (!active || !usingDemo || forceDemo) return;
      clearRecoveryTimer();
      recoveryTimer = window.setTimeout(() => {
        recoveryTimer = undefined;
        if (!active || !usingDemo) return;
        if (transportReady) {
          void loadSnapshotAfterSubscribe();
        } else {
          scheduleRecovery();
        }
      }, runtimeConfig.demoRecoveryRetryMs);
    }

    function activateDemo() {
      if (!active) return;
      if (connectionTimer !== undefined) window.clearTimeout(connectionTimer);
      if (!usingDemo) {
        usingDemo = true;
        snapshotReadyRef.current = false;
        if (hasRemoteSnapshot && preservedRemoteState === null) {
          preservedRemoteState = stateRef.current;
        }
        stopDemo?.();
        const snapshot = createDemoSnapshot(symbol, interval);
        setState(withConnectionState({
          ...stateFromSnapshot(snapshot),
          dataMode: "DEMO",
        }, "DEMO"));
        stopDemo = startDemoStream(symbol, interval, pushDemoEvent);
      }
      scheduleRecovery();
    }

    async function loadForecastAfterSnapshot(generation: number) {
      try {
        const forecast = await fetchForecastSnapshot(symbol);
        if (!active || generation !== loadGeneration || usingDemo) return;
        setState((current) => mergeForecastBootstrap(current, forecast));
      } catch {
        // Forecasting is optional. Its failure must never degrade the live
        // market stream or activate the client-side demo fallback.
      }
    }

    async function loadSnapshotAfterSubscribe() {
      if (!active || !transportReady) return;
      const generation = ++loadGeneration;
      if (!usingDemo) snapshotReadyRef.current = false;
      try {
        const snapshot = await fetchInitialSnapshot(symbol, interval);
        if (!active || generation !== loadGeneration) return;
        const queued = queueRef.current.splice(0);
        const shouldPreserveEphemeral = hasRemoteSnapshot;
        const preserveFrom = preservedRemoteState;
        hasRemoteSnapshot = true;
        preservedRemoteState = null;
        usingDemo = false;
        stopDemo?.();
        stopDemo = undefined;
        clearRecoveryTimer();
        snapshotReadyRef.current = true;
        lastMessageAtRef.current = Date.now();
        const loaded = mergeQueuedEvents(snapshot, queued);
        setState((current) => withConnectionState(
          shouldPreserveEphemeral
            ? preserveEphemeralBuffers(preserveFrom ?? current, loaded)
            : loaded,
          "LIVE",
        ));
        void loadForecastAfterSnapshot(generation);
      } catch {
        if (!active || generation !== loadGeneration) return;
        activateDemo();
      }
    }

    connectionTimer = window.setTimeout(activateDemo, runtimeConfig.connectionTimeoutMs + 500);
    if (forceDemo) {
      activateDemo();
    } else {
      disconnect = connectLiveClient(symbol, interval, {
        onEvent: pushLiveEvent,
        onState: (connection: ConnectionState) => {
          if (!active) return;
          if (connection !== "LIVE") {
            transportReady = false;
            loadGeneration += 1;
            queueRef.current = [];
          }
          if (usingDemo || connection === "LIVE") return;
          // A disconnect can interrupt the initial REST request after the
          // connection watchdog was cleared. Keep the fallback reachable.
          if (!hasRemoteSnapshot && connectionTimer === undefined) {
            connectionTimer = window.setTimeout(activateDemo, runtimeConfig.connectionTimeoutMs + 500);
          }
          setState((current) => withConnectionState(current, connection));
        },
        onSubscribed: () => {
          if (!active) return;
          // The timeout only guards the initial WebSocket connection. Once the
          // subscriptions exist, snapshot loading has its own timeout/fallback.
          if (connectionTimer !== undefined) window.clearTimeout(connectionTimer);
          connectionTimer = undefined;
          transportReady = true;
          void loadSnapshotAfterSubscribe();
        },
      });
    }

    const flushTimer = window.setInterval(flush, 120);

    const staleTimer = window.setInterval(() => {
      if (!active || usingDemo || !snapshotReadyRef.current) return;
      if (Date.now() - lastMessageAtRef.current <= runtimeConfig.staleAfterMs) return;
      setState((current) =>
        current.connection === "LIVE" ? withConnectionState(current, "STALE") : current,
      );
    }, 1_000);

    return () => {
      active = false;
      loadGeneration += 1;
      if (connectionTimer !== undefined) window.clearTimeout(connectionTimer);
      clearRecoveryTimer();
      window.clearInterval(flushTimer);
      window.clearInterval(staleTimer);
      stopDemo?.();
      disconnect?.();
    };
  }, [forceDemo, interval, symbol]);

  return state;
}
