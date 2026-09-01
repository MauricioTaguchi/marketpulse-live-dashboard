package com.mauricio.marketpulse.marketdata.domain;

public record MarketDescriptor(
        String provider,
        String symbol,
        String baseAsset,
        String quoteAsset,
        boolean enabled
) {
}
