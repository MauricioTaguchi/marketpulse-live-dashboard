package com.mauricio.marketpulse.marketdata.domain;

import java.math.BigDecimal;

public record ForecastDataQuality(
        int closedCandlesUsed,
        int consecutiveCandles,
        BigDecimal coveragePercent,
        long latestCandleAgeSeconds
) {
}
