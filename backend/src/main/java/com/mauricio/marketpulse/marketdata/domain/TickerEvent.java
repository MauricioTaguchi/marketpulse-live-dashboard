package com.mauricio.marketpulse.marketdata.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record TickerEvent(
        String provider,
        String symbol,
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
        Instant receivedAt
) implements MarketEvent {

    public TickerEvent {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(lastPrice, "lastPrice");
        Objects.requireNonNull(bidPrice, "bidPrice");
        Objects.requireNonNull(askPrice, "askPrice");
        Objects.requireNonNull(openPrice24h, "openPrice24h");
        Objects.requireNonNull(sourceEventTime, "sourceEventTime");
        Objects.requireNonNull(receivedAt, "receivedAt");
    }

    @Override
    public String streamType() {
        return "ticker";
    }

    @Override
    public long sourceSequence() {
        return sourceEventTime.toEpochMilli();
    }
}
