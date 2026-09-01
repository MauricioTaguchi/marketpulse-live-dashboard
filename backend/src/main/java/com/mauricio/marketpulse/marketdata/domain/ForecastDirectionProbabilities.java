package com.mauricio.marketpulse.marketdata.domain;

import java.math.BigDecimal;
import java.util.Objects;

public record ForecastDirectionProbabilities(
        BigDecimal stableThresholdPercent,
        BigDecimal upProbabilityPercent,
        BigDecimal stableProbabilityPercent,
        BigDecimal downProbabilityPercent,
        ForecastDirection label,
        String probabilityBasis
) {
    public ForecastDirectionProbabilities {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(probabilityBasis, "probabilityBasis");
    }
}
