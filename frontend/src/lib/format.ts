import type { ChartInterval, MarketSymbol } from "../types/market";

export const INTERVAL_LABEL: Record<ChartInterval, string> = {
  "1m": "1 min",
  "5m": "5 min",
  "15m": "15 min",
  "1h": "1 h",
};

const priceFormatters = new Map<number, Intl.NumberFormat>();

function priceFormatter(decimals: number): Intl.NumberFormat {
  const cached = priceFormatters.get(decimals);
  if (cached) return cached;
  const formatter = new Intl.NumberFormat("en-US", {
    minimumFractionDigits: decimals,
    maximumFractionDigits: decimals,
  });
  priceFormatters.set(decimals, formatter);
  return formatter;
}

export function symbolLabel(symbol: MarketSymbol): string {
  return symbol.replace("USDT", "/USDT");
}

export function baseAsset(symbol: MarketSymbol): string {
  return symbol.replace("USDT", "");
}

export function formatPrice(value: number, symbol: MarketSymbol): string {
  const decimals = symbol === "BTCUSDT" ? 2 : 2;
  return priceFormatter(decimals).format(value);
}

export function formatCompactAmount(value: number): string {
  const abs = Math.abs(value);
  if (abs >= 1_000_000_000) return `${(value / 1_000_000_000).toFixed(1)}B`;
  if (abs >= 1_000_000) return `${(value / 1_000_000).toFixed(1)}M`;
  return priceFormatter(2).format(value);
}

export function formatPercent(value: number): string {
  const sign = value >= 0 ? "+" : "";
  return `${sign}${priceFormatter(2).format(value)}%`;
}

export function formatInteger(value: number): string {
  return new Intl.NumberFormat("en-US", { maximumFractionDigits: 0 }).format(value);
}

export function formatDecimal(value: number, digits = 2): string {
  return priceFormatter(digits).format(value);
}

export function formatTime(value: string, withMilliseconds = false): string {
  const date = new Date(value);
  return new Intl.DateTimeFormat("en-US", {
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    fractionalSecondDigits: withMilliseconds ? 3 : undefined,
    hour12: false,
    timeZone: "UTC",
  }).format(date);
}

export function formatDateTime(value: string): string {
  return new Intl.DateTimeFormat("en-US", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hour12: false,
    timeZone: "America/Sao_Paulo",
    timeZoneName: "short",
  }).format(new Date(value));
}
