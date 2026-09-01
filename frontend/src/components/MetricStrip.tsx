import { memo } from "react";

export interface MetricItem {
  label: string;
  value: string;
  tone?: "positive" | "negative" | "neutral";
  direction?: "up" | "down";
}

export const MetricStrip = memo(function MetricStrip({ items }: { items: MetricItem[] }) {
  return (
    <section className="metric-strip" aria-label="Key metrics">
      {items.map((item) => (
        <div className="metric-card" key={item.label}>
          <span className="metric-card__label">{item.label}</span>
          <span className={`metric-card__value metric-card__value--${item.tone ?? "neutral"}`}>
            {item.value}
            {item.direction ? <span className="metric-card__direction" aria-label={item.direction === "up" ? "up" : "down"}>{item.direction === "up" ? "↗" : "↘"}</span> : null}
          </span>
        </div>
      ))}
    </section>
  );
});
