package com.mauricio.marketpulse.marketdata.domain;

import java.math.BigDecimal;
import java.time.Instant;

public record MarketSnapshot(
        int schemaVersion,
        String provider,
        String symbol,
        long version,
        BigDecimal lastPrice,
        BigDecimal bidPrice,
        BigDecimal askPrice,
        BigDecimal openPrice24h,
        BigDecimal priceChange,
        BigDecimal priceChangePercent,
        BigDecimal highPrice24h,
        BigDecimal lowPrice24h,
        BigDecimal baseVolume24h,
        BigDecimal quoteVolume24h,
        Instant sourceEventTime,
        Instant updatedAt,
        DataStatus status
) {
}
