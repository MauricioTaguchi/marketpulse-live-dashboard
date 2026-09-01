package com.mauricio.marketpulse.api;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.MarketEvent;

import java.math.BigDecimal;
import java.time.Instant;

public record CandleResponse(
        int schemaVersion,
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
) {
    public static CandleResponse from(CandleEvent candle) {
        return new CandleResponse(
                MarketEvent.SCHEMA_VERSION,
                candle.provider(), candle.symbol(), candle.interval(),
                candle.openTime(), candle.closeTime(),
                candle.openPrice(), candle.highPrice(), candle.lowPrice(), candle.closePrice(),
                candle.baseVolume(), candle.quoteVolume(), candle.takerBuyQuoteVolume(),
                candle.tradeCount(), candle.lastTradeId(), candle.closed(),
                candle.sourceEventTime(), candle.receivedAt()
        );
    }
}
