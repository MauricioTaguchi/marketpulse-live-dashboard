import { memo } from "react";
import { formatDateTime } from "../lib/format";

export const DashboardFooter = memo(function DashboardFooter({ updatedAt, view, demo }: { updatedAt: string; view: "overview" | "pipeline"; demo: boolean }) {
  const source = demo ? "local deterministic simulator" : "Binance Spot";
  return (
    <footer className="dashboard-footer">
      <p>{view === "overview" ? `Source: ${source} · Educational data only; not financial advice.` : `Source: ${demo ? "simulated telemetry" : "MarketPulse pipeline metrics"} · 5 min rolling window.`}{demo ? " · Demo mode." : ""}</p>
      {view === "overview" ? <p>Updated: <time dateTime={updatedAt}>{formatDateTime(updatedAt)}</time></p> : null}
    </footer>
  );
});
