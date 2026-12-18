package com.mauricio.marketpulse.marketdata.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record CandleEvent(
        String provider,
        String symbol,
        String interval,
        Instant openTime,
        Instant closeTime,
        BigDecimal openPrice,
        BigDecimal highPrice,
        BigDecimal lowPrice,
        BigDecimal closePrice,
        BigDecimal baseVolume,
        BigDecimal quoteVolume,
        BigDecimal takerBuyQuoteVolume,
        long tradeCount,
        long lastTradeId,
        boolean closed,
        Instant sourceEventTime,
        Instant receivedAt
) implements MarketEvent {

    public CandleEvent {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(openTime, "openTime");
        Objects.requireNonNull(closeTime, "closeTime");
        Objects.requireNonNull(openPrice, "openPrice");
        Objects.requireNonNull(highPrice, "highPrice");
        Objects.requireNonNull(lowPrice, "lowPrice");
        Objects.requireNonNull(closePrice, "closePrice");
        Objects.requireNonNull(baseVolume, "baseVolume");
        Objects.requireNonNull(quoteVolume, "quoteVolume");
        Objects.requireNonNull(sourceEventTime, "sourceEventTime");
        Objects.requireNonNull(receivedAt, "receivedAt");
    }

    @Override
    public String streamType() {
        return "kline_" + interval;
    }

    @Override
    public long sourceSequence() {
        // Historical candles carry -1. A timestamp is never a trade ID.
        return lastTradeId;
    }
}
