import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { createDemoSnapshot } from "../data/demo";
import { ForecastPanel } from "./ForecastPanel";

const baseForecast = createDemoSnapshot(
  "BTCUSDT",
  "1m",
  Date.UTC(2026, 7, 31, 12),
).forecast!;

function activeForecast() {
  return {
    ...baseForecast,
    generatedAt: new Date().toISOString(),
    validUntil: new Date(Date.now() + 60_000).toISOString(),
  };
}

describe("ForecastPanel", () => {
  afterEach(() => vi.useRealTimers());

  it("renders an accessible ready forecast and switches horizons without moving focus", async () => {
    const user = userEvent.setup();
    const forecast = activeForecast();
    const { rerender } = render(
      <ForecastPanel forecast={forecast} symbol="BTCUSDT" connection="LIVE" />,
    );

    expect(screen.getByRole("region", { name: "Price forecast" })).toBeInTheDocument();
    expect(screen.getByRole("group", { name: "Forecast horizon" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "15 minutes" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("button", { name: "1 hour" })).toHaveAttribute("aria-pressed", "false");
    expect(screen.getByText("80% prediction interval")).toBeInTheDocument();
    expect(screen.getByText("Rise")).toBeInTheDocument();
    expect(screen.getByText("Stable")).toBeInTheDocument();
    expect(screen.getByText("Fall")).toBeInTheDocument();
    expect(screen.getByText("Simulation only")).toBeInTheDocument();
    expect(screen.getByText(/Lower bound:/)).toBeInTheDocument();
    expect(screen.getByText(/Upper bound:/)).toBeInTheDocument();
    expect(screen.getByRole("note", { name: "Forecast disclaimer" })).toHaveTextContent(/simulation only/i);
    expect(screen.getByRole("note", { name: "Forecast disclaimer" })).toHaveTextContent(/financial advice/i);

    const oneHour = screen.getByRole("button", { name: "1 hour" });
    await user.click(oneHour);
    expect(oneHour).toHaveAttribute("aria-pressed", "true");
    expect(oneHour).toHaveFocus();

    rerender(<ForecastPanel forecast={{ ...forecast }} symbol="BTCUSDT" connection="LIVE" />);
    expect(screen.getByRole("button", { name: "1 hour" })).toHaveFocus();
  });

  it("shows explicit disabled and loading states without fabricated zero values", () => {
    const forecast = activeForecast();
    const { rerender } = render(
      <ForecastPanel
        forecast={{
          ...forecast,
          status: "DISABLED",
          asOf: null,
          referencePrice: null,
          validUntil: new Date().toISOString(),
          forecasts: [],
          statusMessage: "Forecasting is disabled by configuration.",
        }}
        symbol="BTCUSDT"
        connection="LIVE"
      />,
    );

    expect(screen.getByText("Forecasting is disabled")).toBeInTheDocument();
    expect(screen.getByText("Forecasting is disabled by configuration.")).toBeInTheDocument();
    expect(screen.queryByText(/0\.00 USDT/)).not.toBeInTheDocument();

    rerender(<ForecastPanel forecast={null} symbol="BTCUSDT" connection="CONNECTING" />);
    expect(screen.getByRole("region", { name: "Price forecast" })).toHaveAttribute("aria-busy", "true");
    expect(screen.getByRole("status")).toHaveTextContent("Loading forecast");
    expect(screen.getByRole("note", { name: "Forecast disclaimer" })).toBeVisible();
  });

  it("expires a ready forecast locally without waiting for another market event", () => {
    vi.useFakeTimers();
    const now = Date.UTC(2026, 7, 31, 12);
    vi.setSystemTime(now);
    const forecast = {
      ...baseForecast,
      generatedAt: new Date(now).toISOString(),
      validUntil: new Date(now + 4_000).toISOString(),
    };
    render(<ForecastPanel forecast={forecast} symbol="BTCUSDT" connection="LIVE" />);
    expect(screen.getByText("Projected price")).toBeInTheDocument();

    act(() => vi.advanceTimersByTime(5_000));

    expect(screen.getByText("Forecast expired")).toBeInTheDocument();
    expect(screen.queryByText("Projected price")).not.toBeInTheDocument();
  });
});
