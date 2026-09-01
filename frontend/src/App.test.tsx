import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createDemoSnapshot } from "./data/demo";
import { stateFromSnapshot } from "./lib/liveState";

const demoState = {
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
  });

  it("changes the symbol and theme through accessible controls", async () => {
    const user = userEvent.setup();
    render(<App />);

    await user.selectOptions(screen.getByRole("combobox", { name: "Select market pair" }), "ETHUSDT");
    expect(await screen.findByRole("heading", { name: /ETH\/USDT · 1 min candles/ })).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Switch to light theme" }));
    expect(document.documentElement).toHaveAttribute("data-theme", "light");
  });
});
