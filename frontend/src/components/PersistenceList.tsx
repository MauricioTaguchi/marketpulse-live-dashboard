import { memo } from "react";
import type { PersistenceMetric } from "../types/market";

export const PersistenceList = memo(function PersistenceList({ metrics }: { metrics: PersistenceMetric[] }) {
  return (
    <dl className="persistence-list">
      {metrics.map((metric) => (
        <div key={metric.name}><dt>{metric.name}</dt><dd className={`health-value health-value--${metric.state.toLowerCase()}`}>{metric.value}</dd></div>
      ))}
    </dl>
  );
});
