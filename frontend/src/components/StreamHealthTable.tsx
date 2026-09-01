import { memo } from "react";
import { formatDecimal, formatInteger, formatTime } from "../lib/format";
import type { StreamHealth } from "../types/market";
import { HealthBadge } from "./HealthBadge";

export const StreamHealthTable = memo(function StreamHealthTable({ streams }: { streams: StreamHealth[] }) {
  return (
    <div className="table-scroll pipeline-table-scroll">
      <table className="data-table health-table">
        <thead><tr><th>Stream</th><th>Status</th><th>Freshness</th><th>Last event</th><th>Events received</th></tr></thead>
        <tbody>{streams.map((stream) => (
          <tr key={stream.name}>
            <td>{stream.name}</td>
            <td><HealthBadge state={stream.state} /></td>
            <td className="numeric">{formatDecimal(stream.freshnessSeconds, 1)} s</td>
            <td className="numeric">{formatTime(stream.lastEvent, true)}</td>
            <td className="numeric">{stream.receivedEvents > 0 ? formatInteger(stream.receivedEvents) : "—"}</td>
          </tr>
        ))}</tbody>
      </table>
    </div>
  );
});
