package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.ForecastBacktest;
import com.mauricio.marketpulse.marketdata.domain.ForecastDataQuality;
import com.mauricio.marketpulse.marketdata.domain.ForecastDirection;
import com.mauricio.marketpulse.marketdata.domain.ForecastDirectionProbabilities;
import com.mauricio.marketpulse.marketdata.domain.ForecastModel;
import com.mauricio.marketpulse.marketdata.domain.ForecastPoint;
import com.mauricio.marketpulse.marketdata.domain.ForecastPredictionInterval;
import com.mauricio.marketpulse.marketdata.domain.ForecastSnapshot;
import com.mauricio.marketpulse.marketdata.domain.ForecastStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure, side-effect-free statistical forecasting and walk-forward validation.
 * Prices remain {@link BigDecimal} at the public boundary; logarithmic model
 * calculations use finite-checked doubles internally.
 */
@Component
public final class ForecastEngine {

    public static final int SHORT_HORIZON_MINUTES = 15;
    public static final int LONG_HORIZON_MINUTES = 60;
    public static final List<Integer> HORIZONS_MINUTES =
            List.of(SHORT_HORIZON_MINUTES, LONG_HORIZON_MINUTES);
    public static final int MINIMUM_TRAINING_RETURNS = 60;
    public static final int EWMA_LOOKBACK_RETURNS = 180;
    public static final String PROBABILITY_BASIS = "EMPIRICAL_RESIDUAL_FREQUENCY";

    private static final Duration CANDLE_INTERVAL = Duration.ofMinutes(1);
    private static final double EWMA_DECAY = 0.94d;
    private static final double DRIFT_SHRINK_FACTOR = 0.50d;
    private static final double ROBUST_MAD_SCALE = 1.4826d;
    private static final double ROBUST_WINSOR_LIMIT = 3.0d;
    private static final double MINIMUM_SCALED_MAD = 1.0e-12d;
    private static final double SHORT_MAX_RAW_LOG_RETURN = 0.03d;
    private static final double LONG_MAX_RAW_LOG_RETURN = 0.06d;
    private static final double PREDICTION_INTERVAL_QUANTILE = 0.10d;
    private static final int MINIMUM_VALIDATION_SEGMENT_SAMPLES = 20;
    // Three blocks, two gaps between blocks and one final horizon for the last outcome.
    public static final int MINIMUM_HISTORY = MINIMUM_TRAINING_RETURNS
            + 3 * MINIMUM_VALIDATION_SEGMENT_SAMPLES + 3 * LONG_HORIZON_MINUTES;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal PREDICTION_INTERVAL_PERCENT = BigDecimal.valueOf(80);
    private static final MathContext MATH_CONTEXT = MathContext.DECIMAL128;
    private static final int OUTPUT_SCALE = 8;

    public ForecastSnapshot forecast(
            String provider,
            String symbol,
            Collection<CandleEvent> candles,
            Instant generatedAt,
            int minimumHistory,
            Duration maxDataAge
    ) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(candles, "candles");
        Objects.requireNonNull(generatedAt, "generatedAt");
        Objects.requireNonNull(maxDataAge, "maxDataAge");
        if (minimumHistory < MINIMUM_HISTORY) {
            throw new IllegalArgumentException(
                    "minimumHistory must be at least " + MINIMUM_HISTORY
            );
        }
        if (maxDataAge.isNegative() || maxDataAge.isZero()) {
            throw new IllegalArgumentException("maxDataAge must be positive");
        }

        List<CandleEvent> usable = usableCandles(provider, symbol, candles, generatedAt);
        List<CandleEvent> consecutive = latestConsecutiveSuffix(usable);
        CandleEvent latest = consecutive.isEmpty() ? null : consecutive.get(consecutive.size() - 1);
        Duration latestAge = latest == null
                ? Duration.ZERO
                : Duration.between(latest.closeTime(), generatedAt);
        long latestAgeSeconds = Math.max(0L, latestAge.toSeconds());
        ForecastDataQuality dataQuality = new ForecastDataQuality(
                usable.size(),
                consecutive.size(),
                coveragePercent(consecutive.size(), minimumHistory),
                latestAgeSeconds
        );

        if (consecutive.size() < minimumHistory) {
            return unavailable(
                    provider,
                    symbol,
                    latest,
                    ForecastStatus.INSUFFICIENT_DATA,
                    dataQuality,
                    generatedAt,
                    "At least %d consecutive closed one-minute candles are required; %d available."
                            .formatted(minimumHistory, consecutive.size())
            );
        }
        if (latestAge.compareTo(maxDataAge) > 0) {
            return unavailable(
                    provider,
                    symbol,
                    latest,
                    ForecastStatus.STALE_DATA,
                    dataQuality,
                    generatedAt,
                    "Latest closed candle is %d seconds old; maximum allowed age is %d seconds."
                            .formatted(latestAgeSeconds, maxDataAge.toSeconds())
            );
        }

        List<Double> prices = consecutive.stream()
                .map(candle -> candle.closePrice().doubleValue())
                .toList();
        List<Double> logReturns = logReturns(prices);
        List<ForecastPoint> points = new ArrayList<>(HORIZONS_MINUTES.size());
        for (int horizon : HORIZONS_MINUTES) {
            ForecastPoint point = forecastHorizon(
                    prices,
                    logReturns,
                    latest.closeTime(),
                    horizon
            );
            if (point == null) {
                return unavailable(
                        provider,
                        symbol,
                        latest,
                        ForecastStatus.INSUFFICIENT_DATA,
                        dataQuality,
                        generatedAt,
                        "The available history could not produce a finite validated forecast."
                );
            }
            points.add(point);
        }

        return new ForecastSnapshot(
                ForecastSnapshot.SCHEMA_VERSION,
                provider,
                symbol,
                ForecastSnapshot.INTERVAL,
                latest.closeTime(),
                normalize(latest.closePrice()),
                ForecastStatus.READY,
                points,
                dataQuality,
                generatedAt,
                latest.closeTime().plus(maxDataAge),
                "Forecast generated from closed, consecutive one-minute candles.",
                ForecastSnapshot.DISCLAIMER
        );
    }

    private ForecastPoint forecastHorizon(
            List<Double> prices,
            List<Double> logReturns,
            Instant referenceTime,
            int horizonMinutes
    ) {
        double stableThreshold = stableThreshold(horizonMinutes);
        List<ValidationSample> validation = walkForward(prices, logReturns, horizonMinutes);
        ValidationSplit split = chronologicalSplit(validation, horizonMinutes);
        if (split == null) {
            return null;
        }

        double candidateMae = split.selection().stream()
                .mapToDouble(ValidationSample::candidateAbsoluteErrorPercent)
                .average()
                .orElse(Double.POSITIVE_INFINITY);
        double baselineMae = split.selection().stream()
                .mapToDouble(ValidationSample::baselineAbsoluteErrorPercent)
                .average()
                .orElse(Double.POSITIVE_INFINITY);
        ForecastModel selectedModel = Double.isFinite(candidateMae)
                && candidateMae < baselineMae
                ? ForecastModel.EWMA_LOG_RETURN
                : ForecastModel.NAIVE_RANDOM_WALK;

        List<Double> calibrationResiduals = sortedResiduals(split.calibration(), selectedModel);
        if (calibrationResiduals.size() != split.calibration().size()) {
            return null;
        }
        double calibrationQ10 = quantile(
                calibrationResiduals,
                PREDICTION_INTERVAL_QUANTILE
        );
        double calibrationQ50 = quantile(calibrationResiduals, 0.50d);
        double calibrationQ90 = quantile(
                calibrationResiduals,
                1.0d - PREDICTION_INTERVAL_QUANTILE
        );
        ForecastBacktest backtest = backtest(
                split.holdout(),
                selectedModel,
                calibrationResiduals,
                calibrationQ10,
                calibrationQ50,
                calibrationQ90,
                stableThreshold
        );

        // Metrics above remain a true chronological holdout. Once recorded, all
        // resolved walk-forward residuals may be used to refit the current point.
        List<Double> refitResiduals = sortedResiduals(validation, selectedModel);
        if (refitResiduals.size() != validation.size()) {
            return null;
        }
        double q10 = quantile(refitResiduals, PREDICTION_INTERVAL_QUANTILE);
        double q50 = quantile(refitResiduals, 0.50d);
        double q90 = quantile(refitResiduals, 1.0d - PREDICTION_INTERVAL_QUANTILE);
        double nextCandidateReturn = robustCandidateLogReturn(
                logReturns,
                logReturns.size(),
                horizonMinutes
        );
        double nextModelReturn = selectedModel == ForecastModel.EWMA_LOG_RETURN
                ? nextCandidateReturn
                : 0.0d;
        double projectedReturn = nextModelReturn + q50;
        double lowerReturn = nextModelReturn + q10;
        double upperReturn = nextModelReturn + q90;
        double referencePrice = prices.get(prices.size() - 1);
        double projectedPrice = priceFromLogReturn(referencePrice, projectedReturn);
        double lowerPrice = priceFromLogReturn(referencePrice, lowerReturn);
        double upperPrice = priceFromLogReturn(referencePrice, upperReturn);
        if (!allFinitePositive(projectedPrice, lowerPrice, upperPrice)
                || lowerPrice > projectedPrice
                || projectedPrice > upperPrice) {
            return null;
        }

        ForecastDirectionProbabilities probabilities = probabilities(
                refitResiduals,
                nextModelReturn,
                stableThreshold
        );

        return new ForecastPoint(
                horizonMinutes,
                referenceTime.plus(horizonMinutes, ChronoUnit.MINUTES),
                selectedModel,
                normalize(projectedPrice),
                normalize(percentFromLogReturn(projectedReturn)),
                new ForecastPredictionInterval(
                        normalize(PREDICTION_INTERVAL_PERCENT),
                        normalize(lowerPrice),
                        normalize(upperPrice),
                        normalize(percentFromLogReturn(lowerReturn)),
                        normalize(percentFromLogReturn(upperReturn))
                ),
                probabilities,
                backtest
        );
    }

    private static List<ValidationSample> walkForward(
            List<Double> prices,
            List<Double> logReturns,
            int horizonMinutes
    ) {
        List<ValidationSample> samples = new ArrayList<>();
        int lastOrigin = prices.size() - horizonMinutes - 1;
        for (int origin = MINIMUM_TRAINING_RETURNS; origin <= lastOrigin; origin++) {
            double currentPrice = prices.get(origin);
            double actualPrice = prices.get(origin + horizonMinutes);
            double candidateLogReturn = robustCandidateLogReturn(
                    logReturns,
                    origin,
                    horizonMinutes
            );
            double candidatePrice = priceFromLogReturn(currentPrice, candidateLogReturn);
            double actualLogReturn = Math.log(actualPrice / currentPrice);
            double candidateAbsoluteError = absolutePercentageError(candidatePrice, actualPrice);
            double baselineAbsoluteError = absolutePercentageError(currentPrice, actualPrice);
            if (Double.isFinite(actualLogReturn)
                    && Double.isFinite(candidateAbsoluteError)
                    && Double.isFinite(baselineAbsoluteError)) {
                samples.add(new ValidationSample(
                        currentPrice,
                        actualPrice,
                        actualLogReturn,
                        candidateLogReturn,
                        candidateAbsoluteError,
                        baselineAbsoluteError
                ));
            }
        }
        return samples;
    }

    private static ValidationSplit chronologicalSplit(List<ValidationSample> samples, int horizon) {
        // Each sample starts at least a minute after the preceding origin. Skip a full
        // horizon so every target is observed strictly before the next block starts.
        int blockSize = (samples.size() - 2 * horizon) / 3;
        if (blockSize < MINIMUM_VALIDATION_SEGMENT_SAMPLES) {
            return null;
        }
        int calibrationStart = blockSize + horizon;
        int holdoutStart = calibrationStart + blockSize + horizon;
        return new ValidationSplit(
                samples.subList(0, blockSize),
                samples.subList(calibrationStart, calibrationStart + blockSize),
                samples.subList(holdoutStart, samples.size())
        );
    }

    private static List<Double> sortedResiduals(
            List<ValidationSample> samples,
            ForecastModel selectedModel
    ) {
        return samples.stream()
                .map(sample -> sample.actualLogReturn()
                        - sample.predictedLogReturn(selectedModel))
                .filter(Double::isFinite)
                .sorted()
                .toList();
    }

    private static ForecastBacktest backtest(
            List<ValidationSample> holdout,
            ForecastModel selectedModel,
            List<Double> calibrationResiduals,
            double q10,
            double q50,
            double q90,
            double stableThreshold
    ) {
        double absoluteErrorSum = 0.0d;
        double squaredErrorSum = 0.0d;
        int directionCorrect = 0;
        int covered = 0;

        for (ValidationSample sample : holdout) {
            double rawPrediction = sample.predictedLogReturn(selectedModel);
            double predictedPrice = priceFromLogReturn(
                    sample.currentPrice(),
                    rawPrediction + q50
            );
            double signedErrorPercent = signedPercentageError(predictedPrice, sample.actualPrice());
            absoluteErrorSum += Math.abs(signedErrorPercent);
            squaredErrorSum += signedErrorPercent * signedErrorPercent;
            ForecastDirection displayedLabel = probabilities(
                    calibrationResiduals,
                    rawPrediction,
                    stableThreshold
            ).label();
            if (displayedLabel == classify(sample.actualLogReturn(), stableThreshold)) {
                directionCorrect++;
            }
            // A constant geometric trend can land a few floating-point steps
            // outside a zero-width interval after division and logarithms.
            double tolerance = 8 * Math.ulp(1.0d);
            if (sample.actualLogReturn() >= rawPrediction + q10 - tolerance
                    && sample.actualLogReturn() <= rawPrediction + q90 + tolerance) {
                covered++;
            }
        }

        int count = holdout.size();
        return new ForecastBacktest(
                count,
                normalize(absoluteErrorSum / count),
                normalize(Math.sqrt(squaredErrorSum / count)),
                normalize(100.0d * directionCorrect / count),
                normalize(100.0d * covered / count)
        );
    }

    private static ForecastDirectionProbabilities probabilities(
            List<Double> residuals,
            double nextModelReturn,
            double stableThreshold
    ) {
        int up = 0;
        int stable = 0;
        int down = 0;
        for (double residual : residuals) {
            ForecastDirection direction = classify(nextModelReturn + residual, stableThreshold);
            switch (direction) {
                case UP -> up++;
                case STABLE -> stable++;
                case DOWN -> down++;
            }
        }

        double denominator = residuals.size() + 3.0d;
        double upProbability = 100.0d * (up + 1.0d) / denominator;
        double stableProbability = 100.0d * (stable + 1.0d) / denominator;
        double downProbability = 100.0d * (down + 1.0d) / denominator;
        ForecastDirection label;
        if (stableProbability >= upProbability && stableProbability >= downProbability) {
            label = ForecastDirection.STABLE;
        } else if (upProbability >= downProbability) {
            label = ForecastDirection.UP;
        } else {
            label = ForecastDirection.DOWN;
        }

        BigDecimal normalizedUp = normalize(upProbability);
        BigDecimal normalizedStable = normalize(stableProbability);
        BigDecimal normalizedDown = ONE_HUNDRED.setScale(OUTPUT_SCALE, RoundingMode.HALF_UP)
                .subtract(normalizedUp, MATH_CONTEXT)
                .subtract(normalizedStable, MATH_CONTEXT)
                .setScale(OUTPUT_SCALE, RoundingMode.HALF_UP);
        return new ForecastDirectionProbabilities(
                normalize(stableThreshold * 100.0d),
                normalizedUp,
                normalizedStable,
                normalizedDown,
                label,
                PROBABILITY_BASIS
        );
    }

    private static List<CandleEvent> usableCandles(
            String provider,
            String symbol,
            Collection<CandleEvent> candles,
            Instant generatedAt
    ) {
        Map<Instant, CandleEvent> distinctByOpenTime = new HashMap<>();
        for (CandleEvent candle : candles) {
            if (candle == null
                    || !candle.closed()
                    || !ForecastSnapshot.INTERVAL.equalsIgnoreCase(candle.interval())
                    || !provider.equalsIgnoreCase(candle.provider())
                    || !symbol.equalsIgnoreCase(candle.symbol())
                    || candle.closeTime().isAfter(generatedAt)
                    || !isPositive(candle.closePrice())) {
                continue;
            }
            distinctByOpenTime.merge(candle.openTime(), candle, ForecastEngine::newerCandle);
        }
        List<CandleEvent> ordered = new ArrayList<>(distinctByOpenTime.values());
        ordered.sort(Comparator.comparing(CandleEvent::openTime));
        return ordered;
    }

    private static List<CandleEvent> latestConsecutiveSuffix(List<CandleEvent> ordered) {
        if (ordered.isEmpty()) {
            return List.of();
        }
        int start = ordered.size() - 1;
        while (start > 0) {
            Duration gap = Duration.between(
                    ordered.get(start - 1).openTime(),
                    ordered.get(start).openTime()
            );
            if (!CANDLE_INTERVAL.equals(gap)) {
                break;
            }
            start--;
        }
        return List.copyOf(ordered.subList(start, ordered.size()));
    }

    private static CandleEvent newerCandle(CandleEvent left, CandleEvent right) {
        int sequenceComparison = Long.compare(left.sourceSequence(), right.sourceSequence());
        if (sequenceComparison != 0) {
            return sequenceComparison > 0 ? left : right;
        }
        return left.sourceEventTime().isAfter(right.sourceEventTime()) ? left : right;
    }

    private static List<Double> logReturns(List<Double> prices) {
        List<Double> returns = new ArrayList<>(Math.max(0, prices.size() - 1));
        for (int index = 1; index < prices.size(); index++) {
            double value = Math.log(prices.get(index) / prices.get(index - 1));
            if (!Double.isFinite(value)) {
                return List.of();
            }
            returns.add(value);
        }
        return returns;
    }

    static double robustCandidateLogReturn(
            List<Double> returns,
            int endExclusive,
            int horizonMinutes
    ) {
        Objects.requireNonNull(returns, "returns");
        if (endExclusive < 1 || endExclusive > returns.size()) {
            throw new IllegalArgumentException("endExclusive must select at least one return");
        }
        double cap = switch (horizonMinutes) {
            case SHORT_HORIZON_MINUTES -> SHORT_MAX_RAW_LOG_RETURN;
            case LONG_HORIZON_MINUTES -> LONG_MAX_RAW_LOG_RETURN;
            default -> throw new IllegalArgumentException("unsupported forecast horizon");
        };
        double rawPrediction = robustEwmaMean(
                returns,
                endExclusive,
                EWMA_LOOKBACK_RETURNS
        ) * horizonMinutes * DRIFT_SHRINK_FACTOR;
        return Math.max(-cap, Math.min(cap, rawPrediction));
    }

    private static double robustEwmaMean(
            List<Double> returns,
            int endExclusive,
            int lookback
    ) {
        int start = Math.max(0, endExclusive - lookback);
        List<Double> sortedWindow = new ArrayList<>(returns.subList(start, endExclusive));
        sortedWindow.sort(Double::compare);
        double median = quantile(sortedWindow, 0.50d);
        List<Double> sortedDeviations = sortedWindow.stream()
                .map(value -> Math.abs(value - median))
                .sorted()
                .toList();
        double scaledMad = ROBUST_MAD_SCALE * quantile(sortedDeviations, 0.50d);
        double lower = median;
        double upper = median;
        if (Double.isFinite(scaledMad) && scaledMad > MINIMUM_SCALED_MAD) {
            lower = median - ROBUST_WINSOR_LIMIT * scaledMad;
            upper = median + ROBUST_WINSOR_LIMIT * scaledMad;
        }

        double weightedSum = 0.0d;
        double weightSum = 0.0d;
        double weight = 1.0d;
        for (int index = endExclusive - 1; index >= start; index--) {
            double winsorized = Math.max(lower, Math.min(upper, returns.get(index)));
            weightedSum += winsorized * weight;
            weightSum += weight;
            weight *= EWMA_DECAY;
        }
        return weightedSum / weightSum;
    }

    private static double quantile(List<Double> sortedValues, double probability) {
        if (sortedValues.size() == 1) {
            return sortedValues.get(0);
        }
        double position = probability * (sortedValues.size() - 1);
        int lowerIndex = (int) Math.floor(position);
        int upperIndex = (int) Math.ceil(position);
        if (lowerIndex == upperIndex) {
            return sortedValues.get(lowerIndex);
        }
        double fraction = position - lowerIndex;
        return sortedValues.get(lowerIndex)
                + fraction * (sortedValues.get(upperIndex) - sortedValues.get(lowerIndex));
    }

    private static ForecastDirection classify(double logReturn, double stableThreshold) {
        double upper = Math.log1p(stableThreshold);
        double lower = Math.log1p(-stableThreshold);
        if (logReturn > upper) {
            return ForecastDirection.UP;
        }
        if (logReturn < lower) {
            return ForecastDirection.DOWN;
        }
        return ForecastDirection.STABLE;
    }

    private static double stableThreshold(int horizonMinutes) {
        return horizonMinutes == SHORT_HORIZON_MINUTES ? 0.001d : 0.002d;
    }

    private static double priceFromLogReturn(double referencePrice, double logReturn) {
        return referencePrice * Math.exp(logReturn);
    }

    private static double percentFromLogReturn(double logReturn) {
        return Math.expm1(logReturn) * 100.0d;
    }

    private static double absolutePercentageError(double predicted, double actual) {
        return Math.abs(signedPercentageError(predicted, actual));
    }

    private static double signedPercentageError(double predicted, double actual) {
        return 100.0d * (predicted - actual) / actual;
    }

    private static boolean allFinitePositive(double... values) {
        for (double value : values) {
            if (!Double.isFinite(value) || value <= 0.0d) {
                return false;
            }
        }
        return true;
    }

    private static boolean isPositive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private static BigDecimal coveragePercent(int consecutiveCandles, int minimumHistory) {
        double coverage = Math.min(100.0d, 100.0d * consecutiveCandles / minimumHistory);
        return normalize(coverage);
    }

    private static BigDecimal normalize(double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("forecast calculation must be finite");
        }
        return normalize(BigDecimal.valueOf(value));
    }

    private static BigDecimal normalize(BigDecimal value) {
        if (value.signum() == 0) {
            return BigDecimal.ZERO.setScale(OUTPUT_SCALE, RoundingMode.HALF_UP);
        }
        return value.setScale(OUTPUT_SCALE, RoundingMode.HALF_UP);
    }

    private static ForecastSnapshot unavailable(
            String provider,
            String symbol,
            CandleEvent latest,
            ForecastStatus status,
            ForecastDataQuality dataQuality,
            Instant generatedAt,
            String statusMessage
    ) {
        return new ForecastSnapshot(
                ForecastSnapshot.SCHEMA_VERSION,
                provider,
                symbol,
                ForecastSnapshot.INTERVAL,
                latest == null ? null : latest.closeTime(),
                latest == null ? null : normalize(latest.closePrice()),
                status,
                List.of(),
                dataQuality,
                generatedAt,
                generatedAt,
                statusMessage,
                ForecastSnapshot.DISCLAIMER
        );
    }

    private record ValidationSample(
            double currentPrice,
            double actualPrice,
            double actualLogReturn,
            double candidateLogReturn,
            double candidateAbsoluteErrorPercent,
            double baselineAbsoluteErrorPercent
    ) {
        private double predictedLogReturn(ForecastModel model) {
            return model == ForecastModel.EWMA_LOG_RETURN ? candidateLogReturn : 0.0d;
        }
    }

    private record ValidationSplit(
            List<ValidationSample> selection,
            List<ValidationSample> calibration,
            List<ValidationSample> holdout
    ) {
        private ValidationSplit {
            selection = List.copyOf(selection);
            calibration = List.copyOf(calibration);
            holdout = List.copyOf(holdout);
        }
    }
}
