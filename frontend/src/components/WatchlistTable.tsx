import { memo } from "react";
import { formatPercent, formatPrice, symbolLabel } from "../lib/format";
import type { MarketSymbol, WatchlistItem } from "../types/market";
import { StarIcon } from "./icons";

export const WatchlistTable = memo(function WatchlistTable({ rows, selected, onSelect }: { rows: WatchlistItem[]; selected: MarketSymbol; onSelect: (symbol: MarketSymbol) => void }) {
  return (
    <div className="table-scroll">
      <table className="data-table watchlist-table">
        <thead><tr><th>Pair</th><th>Price (USDT)</th><th>24h change</th></tr></thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.symbol} className={row.symbol === selected ? "is-selected" : ""}>
              <td>
                <button className="table-row-button" type="button" onClick={() => onSelect(row.symbol)} aria-label={`View ${symbolLabel(row.symbol)}`}>
                  {row.symbol === selected ? <StarIcon className="favorite-icon" /> : <span className="favorite-placeholder" />}
                  {symbolLabel(row.symbol)}
                </button>
              </td>
              <td className="numeric">{formatPrice(row.lastPrice, row.symbol)}</td>
              <td className={`numeric ${row.priceChangePercent24h >= 0 ? "positive" : "negative"}`}>{formatPercent(row.priceChangePercent24h)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
});
