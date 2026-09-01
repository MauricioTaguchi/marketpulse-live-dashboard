package com.mauricio.marketpulse.marketdata.domain;

import java.math.BigDecimal;

public record ForecastBacktest(
        int samples,
        BigDecimal maePercent,
        BigDecimal rmsePercent,
        BigDecimal directionalAccuracyPercent,
        BigDecimal intervalCoveragePercent
) {
}
