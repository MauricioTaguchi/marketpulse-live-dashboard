import { memo } from "react";
import type { QualityMetric } from "../types/market";
import { HealthBadge } from "./HealthBadge";

export const QualityTable = memo(function QualityTable({ metrics }: { metrics: QualityMetric[] }) {
  return (
    <div className="table-scroll">
      <table className="data-table quality-table">
        <thead><tr><th>Metric</th><th>Status</th><th>Value</th><th>Window</th></tr></thead>
        <tbody>{metrics.map((metric) => (
          <tr key={metric.name}><td>{metric.name}</td><td><HealthBadge state={metric.state} /></td><td className="numeric">{metric.value}</td><td>{metric.window}</td></tr>
        ))}</tbody>
      </table>
    </div>
  );
});
