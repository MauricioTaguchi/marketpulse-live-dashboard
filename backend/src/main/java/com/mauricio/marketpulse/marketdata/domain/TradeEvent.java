package com.mauricio.marketpulse.marketdata.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record TradeEvent(
        String provider,
        String symbol,
        long tradeId,
        BigDecimal price,
        BigDecimal quantity,
        boolean buyerMaker,
        Instant sourceEventTime,
        Instant receivedAt
) implements MarketEvent {

    public TradeEvent {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(quantity, "quantity");
        Objects.requireNonNull(sourceEventTime, "sourceEventTime");
        Objects.requireNonNull(receivedAt, "receivedAt");
    }

    @Override
    public String streamType() {
        return "trade";
    }

    @Override
    public long sourceSequence() {
        return tradeId;
    }

    public BigDecimal notional() {
        return price.multiply(quantity);
    }
}
