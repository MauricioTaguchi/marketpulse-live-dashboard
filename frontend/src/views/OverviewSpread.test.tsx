import { render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { AnalyticalKpisPanel } from "../components/AnalyticalKpisPanel";
import { createDemoSnapshot } from "../data/demo";
import { stateFromSnapshot } from "../lib/liveState";
import { kpisFromApi } from "../services/api";
import { OverviewView } from "./OverviewView";

it("shows the volatility reference time and hides truncated five-minute metrics", () => {
  const kpis = kpisFromApi({
    volatilityAsOf: "2026-12-17T11:59:59.999Z",
    volatilityCoverageComplete: false,
    tradeWindowTruncated: true,
    tradeCount5m: 50_000,
    aggressionImbalance5mPercent: 100,
    vwap5m: 110,
    aggressionNotional5m: 500,
  }, 0);
  render(<AnalyticalKpisPanel kpis={kpis} symbol="BTCUSDT" />);
  expect(screen.getByRole("status")).toHaveTextContent("Incomplete 5-minute window");
  expect(screen.getByText("Last close 11:59:59 UTC")).toBeInTheDocument();
  for (const label of ["Aggressor imbalance · 5m", "Trades · 5m", "VWAP · 5m (USDT)"]) {
    expect(screen.getByText(label).nextElementSibling).toHaveTextContent(/^—$/);
  }
});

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
