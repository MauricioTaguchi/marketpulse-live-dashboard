import { memo } from "react";
import type { HealthState } from "../types/market";
import { HealthIcon } from "./icons";

const COPY: Record<HealthState, string> = {
  HEALTHY: "Healthy",
  DEGRADED: "Degraded",
  DOWN: "Unavailable",
};

export const HealthBadge = memo(function HealthBadge({ state }: { state: HealthState }) {
  return (
    <span className={`health-badge health-badge--${state.toLowerCase()}`}>
      <HealthIcon state={state} />
      {COPY[state]}
    </span>
  );
});
