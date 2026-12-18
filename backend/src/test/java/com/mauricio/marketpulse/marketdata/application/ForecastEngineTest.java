package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.ForecastDirection;
import com.mauricio.marketpulse.marketdata.domain.ForecastModel;
import com.mauricio.marketpulse.marketdata.domain.ForecastPoint;
import com.mauricio.marketpulse.marketdata.domain.ForecastSnapshot;
import com.mauricio.marketpulse.marketdata.domain.ForecastStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForecastEngineTest {

    private static final Instant NOW = Instant.parse("2026-09-01T18:00:00Z");
    private final ForecastEngine engine = new ForecastEngine();

    @Test
    void producesBothHorizonsAndSelectsEwmaWhenItStrictlyBeatsRandomWalk() {
        ForecastSnapshot result = forecast(trendingCandles(360, 0.0005d), NOW);

        assertEquals(ForecastStatus.READY, result.status());
        assertEquals(2, result.forecasts().size());
        assertEquals(new BigDecimal("100.00000000"), result.dataQuality().coveragePercent());
        assertEquals(360, result.dataQuality().consecutiveCandles());
        assertFalse(result.validUntil().isBefore(result.generatedAt()));

        ForecastPoint shortForecast = result.forecasts().get(0);
        assertEquals(15, shortForecast.horizonMinutes());
        assertEquals(ForecastModel.EWMA_LOG_RETURN, shortForecast.selectedModel());
        assertEquals(result.asOf().plusSeconds(15L * 60), shortForecast.targetTime());
        assertEquals(ForecastDirection.UP, shortForecast.direction().label());
        assertEquals(
                new BigDecimal("100.00000000"),
                shortForecast.direction().upProbabilityPercent()
                        .add(shortForecast.direction().stableProbabilityPercent())
                        .add(shortForecast.direction().downProbabilityPercent())
        );
        assertTrue(shortForecast.predictionInterval().lowerPrice()
                .compareTo(shortForecast.projectedPrice()) <= 0);
        assertTrue(shortForecast.projectedPrice()
                .compareTo(shortForecast.predictionInterval().upperPrice()) <= 0);
        assertEquals(new BigDecimal("80.00000000"),
                shortForecast.predictionInterval().confidenceLevelPercent());
        assertTrue(shortForecast.backtest().samples() > 0);

        assertEquals(60, result.forecasts().get(1).horizonMinutes());
        assertEquals(new BigDecimal("0.20000000"),
                result.forecasts().get(1).direction().stableThresholdPercent());
    }

    @Test
    void fallsBackToNaiveRandomWalkUnlessEwmaMaeIsStrictlyLower() {
        ForecastSnapshot result = forecast(trendingCandles(300, 0.0d), NOW);

        assertEquals(ForecastStatus.READY, result.status());
        assertTrue(result.forecasts().stream()
                .allMatch(point -> point.selectedModel() == ForecastModel.NAIVE_RANDOM_WALK));
        assertTrue(result.forecasts().stream()
                .allMatch(point -> point.direction().label() == ForecastDirection.STABLE));
    }

    @Test
    void scoresCalibratedPointAndDisplayedProbabilityLabelOnUntouchedHoldout() {
        double minuteReturn = 0.00005d;
        List<CandleEvent> candles = trendingCandles(300, minuteReturn);

        ForecastPoint point = forecast(candles, NOW).forecasts().stream()
                .filter(candidate -> candidate.horizonMinutes() == 60)
                .findFirst()
                .orElseThrow();

        assertEquals(ForecastModel.EWMA_LOG_RETURN, point.selectedModel());
        assertEquals(20, point.backtest().samples());
        assertEquals(new BigDecimal("0.00000000"), point.backtest().maePercent());
        assertEquals(new BigDecimal("0.00000000"), point.backtest().rmsePercent());
        assertEquals(new BigDecimal("100.00000000"),
                point.backtest().directionalAccuracyPercent());
        assertTrue(point.backtest().intervalCoveragePercent()
                .compareTo(new BigDecimal("90.00000000")) >= 0);

        List<Double> returns = candleLogReturns(candles);
        double rawPrediction = ForecastEngine.robustCandidateLogReturn(
                returns,
                returns.size(),
                60
        );
        assertTrue(rawPrediction < Math.log1p(0.002d),
                "the uncalibrated raw model is classified as stable");
        assertTrue(60.0d * minuteReturn > Math.log1p(0.002d),
                "the actual and calibrated direction is up");
    }

    @Test
    void derivesHoldoutMetricsOnlyFromTheChronologicalCalibrationBlock() {
        List<CandleEvent> candles = regimeShiftCandles();
        ForecastPoint point = forecast(candles, NOW).forecasts().stream()
                .filter(candidate -> candidate.horizonMinutes() == 60)
                .findFirst()
                .orElseThrow();
        List<RawSample> samples = rawSamples(candles, 60);
        // For 360 prices the 60-minute origins start at index 60. Calibrate
        // with origins 160..199 (targets 220..259), then score 260..299.
        List<RawSample> calibration = samples.subList(100, 140);
        List<RawSample> holdout = samples.subList(200, 240);
        List<Double> calibrationResiduals = sortedResiduals(
                calibration,
                point.selectedModel()
        );
        double q10 = quantile(calibrationResiduals, 0.10d);
        double q50 = quantile(calibrationResiduals, 0.50d);
        double q90 = quantile(calibrationResiduals, 0.90d);
        ExpectedMetrics expected = expectedMetrics(
                holdout,
                point.selectedModel(),
                calibrationResiduals,
                q10,
                q50,
                q90,
                0.002d
        );

        assertEquals(40, point.backtest().samples());
        assertEquals(expected.maePercent(), point.backtest().maePercent());
        assertEquals(expected.rmsePercent(), point.backtest().rmsePercent());
        assertEquals(expected.directionalAccuracyPercent(),
                point.backtest().directionalAccuracyPercent());
        assertEquals(expected.intervalCoveragePercent(),
                point.backtest().intervalCoveragePercent());

        List<Double> allResiduals = sortedResiduals(samples, point.selectedModel());
        BigDecimal leakyAllSampleMae = expectedMetrics(
                holdout,
                point.selectedModel(),
                allResiduals,
                quantile(allResiduals, 0.10d),
                quantile(allResiduals, 0.50d),
                quantile(allResiduals, 0.90d),
                0.002d
        ).maePercent();
        BigDecimal rawMae = expectedMetrics(
                holdout,
                point.selectedModel(),
                calibrationResiduals,
                q10,
                0.0d,
                q90,
                0.002d
        ).maePercent();
        assertNotEquals(leakyAllSampleMae, point.backtest().maePercent());
        assertNotEquals(rawMae, point.backtest().maePercent());
    }

    @Test
    void withholdsMetricsUntilThereIsRoomForTwoGapsAndThreeValidationBlocks() {
        for (int count : List.of(180, 299)) {
            ForecastSnapshot result = forecast(trendingCandles(count, 0), NOW);
            assertEquals(ForecastStatus.INSUFFICIENT_DATA, result.status());
            assertTrue(result.forecasts().isEmpty());
        }
    }

    @Test
    void pricesUnseenAtEveryHoldoutOriginCannotChangeTheSixtyMinuteBacktest() {
        List<CandleEvent> flat = trendingCandles(300, 0);
        List<CandleEvent> shifted = new ArrayList<>(flat);
        // Holdout origins 220..239 have targets 280..299. In between, 240..279
        // cannot be used for model selection, calibration or holdout scoring.
        for (int i = 240; i < 280; i++) {
            CandleEvent original = flat.get(i);
            shifted.set(i, copy(original, "BTCUSDT", original.openTime(), true,
                    BigDecimal.valueOf(110), i));
        }
        ForecastPoint before = forecast(flat, NOW).forecasts().get(1);
        ForecastPoint after = forecast(shifted, NOW).forecasts().get(1);
        assertEquals(60, before.horizonMinutes());
        assertEquals(20, before.backtest().samples());
        assertEquals(before.selectedModel(), after.selectedModel());
        assertEquals(before.backtest(), after.backtest());
    }

    @Test
    void winsorizesOutliersAndCapsRawDriftBeforeCalibration() {
        List<Double> clean = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            clean.add(0.0001d);
        }
        List<Double> contaminated = new ArrayList<>(clean);
        contaminated.set(contaminated.size() - 1, 1.0d);

        assertEquals(
                ForecastEngine.robustCandidateLogReturn(clean, clean.size(), 60),
                ForecastEngine.robustCandidateLogReturn(
                        contaminated,
                        contaminated.size(),
                        60
                ),
                1.0e-12d
        );

        List<Double> positiveExtreme = java.util.Collections.nCopies(100, 1.0d);
        List<Double> negativeExtreme = java.util.Collections.nCopies(100, -1.0d);
        assertEquals(0.03d, ForecastEngine.robustCandidateLogReturn(
                positiveExtreme, positiveExtreme.size(), 15), 0.0d);
        assertEquals(-0.03d, ForecastEngine.robustCandidateLogReturn(
                negativeExtreme, negativeExtreme.size(), 15), 0.0d);
        assertEquals(0.06d, ForecastEngine.robustCandidateLogReturn(
                positiveExtreme, positiveExtreme.size(), 60), 0.0d);
        assertEquals(-0.06d, ForecastEngine.robustCandidateLogReturn(
                negativeExtreme, negativeExtreme.size(), 60), 0.0d);
    }

    @Test
    void rejectsEarlierHistoryWhenTheLatestSuffixContainsTooFewConsecutiveCandles() {
        List<CandleEvent> history = new ArrayList<>();
        history.addAll(candlesEndingAt(30, NOW.minusSeconds(300L * 60), 0.0002d));
        history.addAll(candlesEndingAt(299, NOW, 0.0002d));

        ForecastSnapshot result = forecast(history, NOW);

        assertEquals(ForecastStatus.INSUFFICIENT_DATA, result.status());
        assertEquals(329, result.dataQuality().closedCandlesUsed());
        assertEquals(299, result.dataQuality().consecutiveCandles());
        assertTrue(result.forecasts().isEmpty());
    }

    @Test
    void reportsStaleDataWithoutPublishingForecastPoints() {
        List<CandleEvent> stale = candlesEndingAt(300, NOW.minus(Duration.ofMinutes(10)), 0.0002d);

        ForecastSnapshot result = forecast(stale, NOW);

        assertEquals(ForecastStatus.STALE_DATA, result.status());
        assertTrue(result.dataQuality().latestCandleAgeSeconds() >= 600);
        assertTrue(result.forecasts().isEmpty());
        assertFalse(result.statusMessage().isBlank());
    }

    @Test
    void usesExactAgeAtTheFreshnessBoundary() {
        ForecastSnapshot exactlyFresh = forecast(
                candlesEndingAt(
                        300,
                        NOW.minus(Duration.ofMinutes(3)).plusMillis(1),
                        0.0002d
                ),
                NOW
        );
        ForecastSnapshot oneMillisecondStale = forecast(
                candlesEndingAt(300, NOW.minus(Duration.ofMinutes(3)), 0.0002d),
                NOW
        );

        assertEquals(ForecastStatus.READY, exactlyFresh.status());
        assertEquals(NOW, exactlyFresh.validUntil());
        assertFalse(exactlyFresh.validUntil().isBefore(exactlyFresh.generatedAt()));
        assertEquals(ForecastStatus.STALE_DATA, oneMillisecondStale.status());
    }

    @Test
    void ignoresFuturePartialWrongMarketAndInvalidPriceCandles() {
        List<CandleEvent> candles = new ArrayList<>(trendingCandles(300, 0.0002d));
        CandleEvent latest = candles.get(candles.size() - 1);
        candles.add(copy(latest, "ETHUSDT", latest.openTime(), true, BigDecimal.TEN, 50_000));
        candles.add(copy(latest, "BTCUSDT", latest.openTime().plusSeconds(60), false,
                BigDecimal.TEN, 50_001));
        candles.add(copy(latest, "BTCUSDT", latest.openTime().plusSeconds(60), true,
                BigDecimal.ZERO, 50_002));
        candles.add(copy(latest, "BTCUSDT", NOW.plusSeconds(60), true,
                BigDecimal.TEN, 50_003));

        ForecastSnapshot result = forecast(candles, NOW);

        assertEquals(ForecastStatus.READY, result.status());
        assertEquals(300, result.dataQuality().closedCandlesUsed());
        assertEquals(300, result.dataQuality().consecutiveCandles());
    }

    @Test
    void leavesMarketValuesNullWhenNoValidHistoryExists() {
        ForecastSnapshot result = forecast(List.of(), NOW);

        assertEquals(ForecastStatus.INSUFFICIENT_DATA, result.status());
        assertNull(result.asOf());
        assertNull(result.referencePrice());
    }

    private ForecastSnapshot forecast(List<CandleEvent> candles, Instant now) {
        return engine.forecast(
                "BINANCE",
                "BTCUSDT",
                candles,
                now,
                ForecastEngine.MINIMUM_HISTORY,
                Duration.ofMinutes(3)
        );
    }

    private static List<CandleEvent> trendingCandles(int count, double logReturnPerMinute) {
        return candlesEndingAt(count, NOW, logReturnPerMinute);
    }

    private static List<CandleEvent> candlesEndingAt(
            int count,
            Instant endExclusive,
            double logReturnPerMinute
    ) {
        List<CandleEvent> candles = new ArrayList<>(count);
        Instant firstOpen = endExclusive.minusSeconds(count * 60L);
        for (int index = 0; index < count; index++) {
            Instant openTime = firstOpen.plusSeconds(index * 60L);
            BigDecimal close = BigDecimal.valueOf(100.0d * Math.exp(logReturnPerMinute * index));
            candles.add(new CandleEvent(
                    "BINANCE",
                    "BTCUSDT",
                    "1m",
                    openTime,
                    openTime.plusSeconds(60).minusMillis(1),
                    close,
                    close,
                    close,
                    close,
                    BigDecimal.ONE,
                    close,
                    null,
                    1,
                    index,
                    true,
                    openTime.plusSeconds(60).minusMillis(1),
                    openTime.plusSeconds(60)
            ));
        }
        return candles;
    }

    private static List<CandleEvent> regimeShiftCandles() {
        List<Double> minuteReturns = new ArrayList<>(359);
        for (int index = 0; index < 359; index++) {
            if (index < 220) {
                minuteReturns.add(0.0004d);
            } else if (index < 260) {
                minuteReturns.add(0.002d);
            } else {
                minuteReturns.add(-0.001d);
            }
        }
        return candlesFromReturns(minuteReturns, NOW);
    }

    private static List<CandleEvent> candlesFromReturns(
            List<Double> minuteReturns,
            Instant endExclusive
    ) {
        List<CandleEvent> candles = new ArrayList<>(minuteReturns.size() + 1);
        Instant firstOpen = endExclusive.minusSeconds((minuteReturns.size() + 1L) * 60L);
        double price = 100.0d;
        for (int index = 0; index <= minuteReturns.size(); index++) {
            Instant openTime = firstOpen.plusSeconds(index * 60L);
            BigDecimal close = BigDecimal.valueOf(price);
            candles.add(new CandleEvent(
                    "BINANCE",
                    "BTCUSDT",
                    "1m",
                    openTime,
                    openTime.plusSeconds(60).minusMillis(1),
                    close,
                    close,
                    close,
                    close,
                    BigDecimal.ONE,
                    close,
                    null,
                    1,
                    index,
                    true,
                    openTime.plusSeconds(60).minusMillis(1),
                    openTime.plusSeconds(60)
            ));
            if (index < minuteReturns.size()) {
                price *= Math.exp(minuteReturns.get(index));
            }
        }
        return candles;
    }

    private static List<Double> candleLogReturns(List<CandleEvent> candles) {
        List<Double> returns = new ArrayList<>(candles.size() - 1);
        for (int index = 1; index < candles.size(); index++) {
            returns.add(Math.log(
                    candles.get(index).closePrice().doubleValue()
                            / candles.get(index - 1).closePrice().doubleValue()
            ));
        }
        return returns;
    }

    private static List<RawSample> rawSamples(
            List<CandleEvent> candles,
            int horizonMinutes
    ) {
        List<Double> prices = candles.stream()
                .map(candle -> candle.closePrice().doubleValue())
                .toList();
        List<Double> returns = candleLogReturns(candles);
        List<RawSample> samples = new ArrayList<>();
        int lastOrigin = prices.size() - horizonMinutes - 1;
        for (int origin = ForecastEngine.MINIMUM_TRAINING_RETURNS;
             origin <= lastOrigin;
             origin++) {
            samples.add(new RawSample(
                    prices.get(origin),
                    prices.get(origin + horizonMinutes),
                    Math.log(prices.get(origin + horizonMinutes) / prices.get(origin)),
                    ForecastEngine.robustCandidateLogReturn(
                            returns,
                            origin,
                            horizonMinutes
                    )
            ));
        }
        return samples;
    }

    private static List<Double> sortedResiduals(
            List<RawSample> samples,
            ForecastModel model
    ) {
        return samples.stream()
                .map(sample -> sample.actualLogReturn() - sample.rawPrediction(model))
                .sorted()
                .toList();
    }

    private static ExpectedMetrics expectedMetrics(
            List<RawSample> holdout,
            ForecastModel model,
            List<Double> calibrationResiduals,
            double q10,
            double q50,
            double q90,
            double stableThreshold
    ) {
        double absoluteErrorSum = 0.0d;
        double squaredErrorSum = 0.0d;
        int correct = 0;
        int covered = 0;
        for (RawSample sample : holdout) {
            double raw = sample.rawPrediction(model);
            double predictedPrice = sample.currentPrice() * Math.exp(raw + q50);
            double error = 100.0d * (predictedPrice - sample.actualPrice())
                    / sample.actualPrice();
            absoluteErrorSum += Math.abs(error);
            squaredErrorSum += error * error;
            if (empiricalLabel(calibrationResiduals, raw, stableThreshold)
                    == classify(sample.actualLogReturn(), stableThreshold)) {
                correct++;
            }
            if (sample.actualLogReturn() >= raw + q10
                    && sample.actualLogReturn() <= raw + q90) {
                covered++;
            }
        }
        int count = holdout.size();
        return new ExpectedMetrics(
                normalized(absoluteErrorSum / count),
                normalized(Math.sqrt(squaredErrorSum / count)),
                normalized(100.0d * correct / count),
                normalized(100.0d * covered / count)
        );
    }

    private static ForecastDirection empiricalLabel(
            List<Double> residuals,
            double rawPrediction,
            double stableThreshold
    ) {
        int up = 1;
        int stable = 1;
        int down = 1;
        for (double residual : residuals) {
            switch (classify(rawPrediction + residual, stableThreshold)) {
                case UP -> up++;
                case STABLE -> stable++;
                case DOWN -> down++;
            }
        }
        if (stable >= up && stable >= down) {
            return ForecastDirection.STABLE;
        }
        return up >= down ? ForecastDirection.UP : ForecastDirection.DOWN;
    }

    private static ForecastDirection classify(double logReturn, double stableThreshold) {
        if (logReturn > Math.log1p(stableThreshold)) {
            return ForecastDirection.UP;
        }
        if (logReturn < Math.log1p(-stableThreshold)) {
            return ForecastDirection.DOWN;
        }
        return ForecastDirection.STABLE;
    }

    private static double quantile(List<Double> sortedValues, double probability) {
        double position = probability * (sortedValues.size() - 1);
        int lower = (int) Math.floor(position);
        int upper = (int) Math.ceil(position);
        if (lower == upper) {
            return sortedValues.get(lower);
        }
        return sortedValues.get(lower)
                + (position - lower) * (sortedValues.get(upper) - sortedValues.get(lower));
    }

    private static BigDecimal normalized(double value) {
        return BigDecimal.valueOf(value).setScale(8, java.math.RoundingMode.HALF_UP);
    }

    private static CandleEvent copy(
            CandleEvent source,
            String symbol,
            Instant openTime,
            boolean closed,
            BigDecimal closePrice,
            long sequence
    ) {
        return new CandleEvent(
                source.provider(),
                symbol,
                source.interval(),
                openTime,
                openTime.plusSeconds(60).minusMillis(1),
                closePrice.signum() > 0 ? closePrice : BigDecimal.ONE,
                closePrice.signum() > 0 ? closePrice : BigDecimal.ONE,
                closePrice.signum() > 0 ? closePrice : BigDecimal.ONE,
                closePrice,
                BigDecimal.ONE,
                BigDecimal.ONE,
                null,
                1,
                sequence,
                closed,
                openTime.plusSeconds(60).minusMillis(1),
                openTime.plusSeconds(60)
        );
    }

    private record RawSample(
            double currentPrice,
            double actualPrice,
            double actualLogReturn,
            double ewmaRawPrediction
    ) {
        private double rawPrediction(ForecastModel model) {
            return model == ForecastModel.EWMA_LOG_RETURN ? ewmaRawPrediction : 0.0d;
        }
    }

    private record ExpectedMetrics(
            BigDecimal maePercent,
            BigDecimal rmsePercent,
            BigDecimal directionalAccuracyPercent,
            BigDecimal intervalCoveragePercent
    ) {
    }
}
