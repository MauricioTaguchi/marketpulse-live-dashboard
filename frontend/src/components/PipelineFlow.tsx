import { memo } from "react";
import { formatInteger, formatTime } from "../lib/format";
import type { PipelineSnapshot } from "../types/market";
import { ArrowRightIcon, StageIcon } from "./icons";
import { HealthBadge } from "./HealthBadge";

interface PipelineFlowProps {
  pipeline: PipelineSnapshot;
  variant?: "overview" | "detail";
}

export const PipelineFlow = memo(function PipelineFlow({ pipeline, variant = "overview" }: PipelineFlowProps) {
  const lastStage = pipeline.stages[pipeline.stages.length - 1];
  return (
    <div className={`pipeline-flow pipeline-flow--${variant}`}>
      <div className="pipeline-flow__scroller" tabIndex={0} aria-label="Horizontal pipeline flow">
        <div className="pipeline-flow__stages">
          {pipeline.stages.map((stage, index) => (
            <div className="pipeline-flow__unit" key={stage.id}>
              <article className={`stage-card stage-card--${stage.state.toLowerCase()}`}>
                <div className="stage-card__heading">
                  <StageIcon stage={stage.id} className={`stage-card__icon stage-card__icon--${stage.id}`} />
                  <div>
                    <h3>{stage.name}</h3>
                    {stage.id === "socket" && stage.state === "DOWN" && stage.lastEvent === null
                      ? <span className="health-badge">Not connected</span>
                      : <HealthBadge state={stage.state} />}
                  </div>
                </div>
                <dl className="stage-card__metrics">
                  <div><dt>Events/s</dt><dd>{stage.eventsPerSecond > 0 ? formatInteger(stage.eventsPerSecond) : "—"}</dd></div>
                  {variant === "overview" ? (
                    <div><dt>Last event</dt><dd>{stage.lastEvent ? formatTime(stage.lastEvent, true) : "—"}</dd></div>
                  ) : (
                    <div><dt>Accum. latency</dt><dd>{stage.accumulatedLatencyMs > 0 ? `${formatInteger(stage.accumulatedLatencyMs)} ms` : "—"}</dd></div>
                  )}
                </dl>
              </article>
              {index < pipeline.stages.length - 1 ? <ArrowRightIcon className="pipeline-flow__arrow" /> : null}
            </div>
          ))}
        </div>
      </div>
      {variant === "overview" ? (
        <div className="pipeline-summary">
          <div><span>Current pipeline rate</span><strong className="positive">{pipeline.throughput > 0 ? `${formatInteger(pipeline.throughput)} events/s` : "—"}</strong></div>
          <div><span>Last observed event</span><strong>{lastStage?.lastEvent ? formatTime(lastStage.lastEvent, true) : "—"}</strong></div>
          <div><span>Ingestion latency p95</span><strong className="positive">{pipeline.latencyP95Ms > 0 ? `${formatInteger(pipeline.latencyP95Ms)} ms` : "—"}</strong></div>
        </div>
      ) : null}
    </div>
  );
});
