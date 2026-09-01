package com.mauricio.marketpulse.marketdata.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record ForecastSnapshot(
        int schemaVersion,
        String provider,
        String symbol,
        String interval,
        Instant asOf,
        BigDecimal referencePrice,
        ForecastStatus status,
        List<ForecastPoint> forecasts,
        ForecastDataQuality dataQuality,
        Instant generatedAt,
        Instant validUntil,
        String statusMessage,
        String disclaimer
) {
    public static final int SCHEMA_VERSION = 1;
    public static final String INTERVAL = "1m";
    public static final String DISCLAIMER =
            "Experimental statistical projection based on historical market data; "
                    + "not investment advice or a guarantee of future performance.";

    public ForecastSnapshot {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(status, "status");
        forecasts = List.copyOf(Objects.requireNonNull(forecasts, "forecasts"));
        Objects.requireNonNull(dataQuality, "dataQuality");
        Objects.requireNonNull(generatedAt, "generatedAt");
        Objects.requireNonNull(validUntil, "validUntil");
        Objects.requireNonNull(statusMessage, "statusMessage");
        Objects.requireNonNull(disclaimer, "disclaimer");
        if (validUntil.isBefore(generatedAt)) {
            throw new IllegalArgumentException("validUntil must not be before generatedAt");
        }
        if (status == ForecastStatus.READY) {
            Objects.requireNonNull(asOf, "asOf is required for a ready forecast");
            Objects.requireNonNull(referencePrice,
                    "referencePrice is required for a ready forecast");
            if (forecasts.isEmpty()) {
                throw new IllegalArgumentException(
                        "at least one forecast point is required when status is READY");
            }
        }
    }
}
