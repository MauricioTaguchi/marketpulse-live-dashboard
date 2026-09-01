package com.mauricio.marketpulse.marketdata.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record ForecastPoint(
        int horizonMinutes,
        Instant targetTime,
        ForecastModel selectedModel,
        BigDecimal projectedPrice,
        BigDecimal projectedReturnPercent,
        ForecastPredictionInterval predictionInterval,
        ForecastDirectionProbabilities direction,
        ForecastBacktest backtest
) {
    public ForecastPoint {
        if (horizonMinutes < 1) {
            throw new IllegalArgumentException("horizonMinutes must be positive");
        }
        Objects.requireNonNull(targetTime, "targetTime");
        Objects.requireNonNull(selectedModel, "selectedModel");
        Objects.requireNonNull(projectedPrice, "projectedPrice");
        Objects.requireNonNull(projectedReturnPercent, "projectedReturnPercent");
        Objects.requireNonNull(predictionInterval, "predictionInterval");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(backtest, "backtest");
    }
}
