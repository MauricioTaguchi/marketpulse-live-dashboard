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
            {item.direction && (
              <svg className="metric-card__direction" width="0.8em" height="0.8em" viewBox="0 0 16 16" aria-hidden="true">
                <path d={item.direction === "up" ? "M2 14 14 2M3 2h11v11" : "M2 2l12 12M3 14h11V3"} fill="none" stroke="currentColor" strokeWidth="2" />
              </svg>
            )}
          </span>
        </div>
      ))}
    </section>
  );
});
