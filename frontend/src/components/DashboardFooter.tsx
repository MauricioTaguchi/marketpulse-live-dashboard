import { memo } from "react";
import { formatDateTime, INTERVAL_LABEL } from "../lib/format";
import type { ChartInterval } from "../types/market";

type FooterProps =
  | { view: "overview"; updatedAt: string; demo: boolean }
  | { view: "pipeline"; interval: ChartInterval; demo: boolean };

export const DashboardFooter = memo(function DashboardFooter(props: FooterProps) {
  if (props.view === "pipeline") {
    return (
      <footer className="dashboard-footer">
        <p>{props.demo ? "Simulated telemetry" : "MarketPulse pipeline metrics"}</p>
        <p>Chart window: {INTERVAL_LABEL[props.interval]}</p>
      </footer>
    );
  }

  return (
    <footer className="dashboard-footer">
      <p>{props.demo ? "Simulated market data" : "Binance Spot"} · For educational use only. This dashboard does not provide financial advice.</p>
      <p>Updated: <time dateTime={props.updatedAt}>{formatDateTime(props.updatedAt)}</time></p>
    </footer>
  );
});
