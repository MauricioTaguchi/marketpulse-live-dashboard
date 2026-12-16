import { memo } from "react";
import { baseAsset, formatDecimal, formatPrice, formatTime } from "../lib/format";
import type { MarketSymbol, Trade } from "../types/market";

export const RecentTradesTable = memo(function RecentTradesTable({ trades, symbol }: { trades: Trade[]; symbol: MarketSymbol }) {
  return (
    <div className="table-scroll trades-scroll" tabIndex={0} aria-label="Scrollable recent trades table">
      <table className="data-table trades-table">
        <thead><tr><th>Price (USDT)</th><th>Quantity ({baseAsset(symbol)})</th><th>Time</th><th>Side</th></tr></thead>
        <tbody>
          {trades.length === 0 ? (
            <tr><td colSpan={4} className="empty-cell">Waiting for live trades…</td></tr>
          ) : trades.map((trade) => (
            <tr key={trade.tradeId}>
              <td className={`numeric ${trade.side === "BUY" ? "positive" : "negative"}`}>{formatPrice(trade.price, symbol)}</td>
              <td className="numeric">{formatDecimal(trade.quantity, 5)}</td>
              <td className="numeric">{formatTime(trade.eventTime)}</td>
              <td className={trade.side === "BUY" ? "positive" : "negative"}>{trade.side === "BUY" ? "Buy" : "Sell"}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
});
