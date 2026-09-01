import { memo } from "react";
import { CHART_INTERVALS, type ChartInterval } from "../types/market";

export const IntervalControl = memo(function IntervalControl({
  value,
  onChange,
  supportedIntervals = CHART_INTERVALS,
}: {
  value: ChartInterval;
  onChange: (interval: ChartInterval) => void;
  supportedIntervals?: readonly ChartInterval[];
}) {
  return (
    <div className="interval-control" role="group" aria-label="Chart interval">
      {CHART_INTERVALS.map((interval) => (
        <button
          key={interval}
          type="button"
          className={interval === value ? "is-active" : ""}
          onClick={() => onChange(interval)}
          aria-pressed={interval === value}
          disabled={!supportedIntervals.includes(interval)}
          title={supportedIntervals.includes(interval) ? undefined : "Available after backend candle aggregation"}
        >
          {interval}
        </button>
      ))}
    </div>
  );
});
