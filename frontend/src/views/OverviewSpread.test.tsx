import { render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { createDemoSnapshot } from "../data/demo";
import { stateFromSnapshot } from "../lib/liveState";
import { kpisFromApi } from "../services/api";
import { OverviewView } from "./OverviewView";

it.each([
  { bidPrice: 0, askPrice: 100 },
  { bidPrice: 100, askPrice: 0 },
  { bidPrice: 101, askPrice: 100 },
  { bidPrice: null, askPrice: 100 },
])("marks both spreads unavailable with bid $bidPrice and ask $askPrice", ({ bidPrice, askPrice }) => {
  const now = Date.UTC(2026, 11, 17, 12);
  const snapshot = createDemoSnapshot("BTCUSDT", "1m", now);
  const state = stateFromSnapshot({
    ...snapshot,
    ticker: { ...snapshot.ticker, bidPrice, askPrice },
    kpis: kpisFromApi({ spreadAbsolute: null, spreadBps: null }, 0, now),
    forecast: null,
  });

  render(
    <OverviewView
      state={state}
      symbol="BTCUSDT"
      interval="1m"
      theme="dark"
      onSymbolChange={vi.fn()}
      onIntervalChange={vi.fn()}
    />,
  );

  const labels = screen.getAllByText("Spread");
  expect(labels).toHaveLength(2);
  for (const label of labels) {
    expect.soft(label.nextElementSibling).toHaveTextContent(/^(—|Unavailable)$/i);
  }
});
