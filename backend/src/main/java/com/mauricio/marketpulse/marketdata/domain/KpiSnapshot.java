package com.mauricio.marketpulse.marketdata.domain;

import java.math.BigDecimal;
import java.time.Instant;

public record KpiSnapshot(
        int schemaVersion,
        String provider,
        String symbol,
        long version,
        BigDecimal return24hPercent,
        BigDecimal spreadAbsolute,
        BigDecimal spreadBps,
        BigDecimal realizedVolatility1hPercent,
        boolean volatilityCoverageComplete,
        BigDecimal aggressionImbalance5mPercent,
        BigDecimal aggressionNotional5m,
        Long tradeCount5m,
        BigDecimal vwap5m,
        Instant computedAt,
        Instant volatilityAsOf,
        boolean tradeWindowTruncated
) {
}
