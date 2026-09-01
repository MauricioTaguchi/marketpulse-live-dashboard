package com.mauricio.marketpulse.marketdata.domain;

import java.math.BigDecimal;

public record ForecastPredictionInterval(
        BigDecimal confidenceLevelPercent,
        BigDecimal lowerPrice,
        BigDecimal upperPrice,
        BigDecimal lowerReturnPercent,
        BigDecimal upperReturnPercent
) {
}
