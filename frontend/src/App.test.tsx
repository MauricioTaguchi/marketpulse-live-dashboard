import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createDemoSnapshot } from "./data/demo";
import type { LiveDashboardState } from "./types/market";
import { stateFromSnapshot } from "./lib/liveState";

const demoState: LiveDashboardState = {
  ...stateFromSnapshot(createDemoSnapshot("BTCUSDT", "1m", Date.UTC(2026, 7, 31, 12))),
  connection: "DEMO" as const,
  dataMode: "DEMO" as const,
};

vi.mock("./hooks/useMarketStream", () => ({
  useMarketStream: () => demoState,
}));

import App from "./App";

describe("MarketPulse", () => {
  beforeEach(() => {
    demoState.connection = "DEMO";
    window.localStorage.clear();
    document.documentElement.dataset.theme = "dark";
  });

  it("navigates between the overview and pipeline views", async () => {
    const user = userEvent.setup();
    render(<App />);
    expect(screen.getByRole("heading", { name: "Market now" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Price forecast · Experimental" })).toBeInTheDocument();
    expect(screen.getByRole("note", { name: "Forecast disclaimer" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Analytical KPIs" })).toBeInTheDocument();
    expect(await screen.findByRole("button", { name: "5m" })).toBeDisabled();

    await user.click(screen.getAllByRole("button", { name: "Pipeline" })[0]);
    expect(screen.getByRole("heading", { name: "Stream health" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Data quality" })).toBeInTheDocument();
    expect(await screen.findByRole("heading", { name: "Throughput and latency · last 15 min" })).toBeInTheDocument();
    expect(screen.getByText(/Chart window: 15 min/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "1h" }));
    expect(screen.getByText(/Chart window: 1 h/)).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Throughput and latency · last 1 h" })).toBeInTheDocument();
  });

  it("reports the unused local WebSocket without invented activity in either view", async () => {
    const user = userEvent.setup();
    render(<App />);
    function checkSocket() {
      const card = screen.getByRole("heading", { name: "WebSocket" }).closest("article");
      expect(card).toHaveTextContent("Not connected");
      expect(card?.querySelectorAll("dd")).toHaveLength(2);
      card?.querySelectorAll("dd").forEach((metric) => expect(metric).toHaveTextContent("—"));
    }
    checkSocket();
    await user.click(screen.getAllByRole("button", { name: "Pipeline" })[0]);
    checkSocket();
  });

  it("changes the symbol and theme through accessible controls", async () => {
    const user = userEvent.setup();
    render(<App />);

    await user.selectOptions(screen.getByRole("combobox", { name: "Select market pair" }), "ETHUSDT");
    expect(await screen.findByRole("heading", { name: /ETH\/USDT · 1 min candles/ })).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Switch to light theme" }));
    expect(document.documentElement).toHaveAttribute("data-theme", "light");
  });

  it("clearly labels a connected demo server and allows switching to local simulation", async () => {
    demoState.connection = "LIVE";
    const user = userEvent.setup();
    render(<App />);
    expect(screen.getByText("Server demo")).toBeInTheDocument();
    expect(screen.getByText("24h volume (USDT)")).toBeInTheDocument();
    expect(screen.queryByText("Price (USD)")).not.toBeInTheDocument();
    expect(screen.queryByText("Live")).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Use local demo" }));
    expect(screen.getByText("Local simulator")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Connect to server" }));
    expect(screen.getByText("Server demo")).toBeInTheDocument();
  });
});
