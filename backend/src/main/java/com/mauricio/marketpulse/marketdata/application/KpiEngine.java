package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.KpiSnapshot;
import com.mauricio.marketpulse.marketdata.domain.MarketSnapshot;
import com.mauricio.marketpulse.marketdata.domain.TradeEvent;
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
import java.util.Optional;

/** Pure, side-effect free calculations for the public KPI contract. */
@Component
public final class KpiEngine {

    public static final int VOLATILITY_CANDLE_COUNT = 61;
    public static final Duration VOLATILITY_INTERVAL = Duration.ofMinutes(1);
    public static final Duration TRADE_WINDOW = Duration.ofMinutes(5);

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final MathContext MATH_CONTEXT = MathContext.DECIMAL128;
    private static final int OUTPUT_SCALE = 8;

    /**
     * Computes all KPIs for one market. Collections may contain other markets;
     * those records are ignored before calculation.
     */
    public KpiSnapshot compute(
            MarketSnapshot snapshot,
            Collection<CandleEvent> candles,
            Collection<TradeEvent> trades,
            Instant computedAt
    ) {
        return compute(snapshot, candles, trades, computedAt, false);
    }

    KpiSnapshot compute(
            MarketSnapshot snapshot,
            Collection<CandleEvent> candles,
            Collection<TradeEvent> trades,
            Instant computedAt,
            boolean tradeWindowTruncated
    ) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(candles, "candles");
        Objects.requireNonNull(trades, "trades");
        Objects.requireNonNull(computedAt, "computedAt");

        Instant minute = computedAt.truncatedTo(ChronoUnit.MINUTES);
        List<CandleEvent> marketCandles = candles.stream()
                .filter(candle -> sameMarket(snapshot, candle.provider(), candle.symbol()))
                .filter(candle -> candle.closed() && "1m".equals(candle.interval()))
                .filter(candle -> !candle.closeTime().isAfter(computedAt) && candle.openTime().isBefore(minute))
                .toList();
        Instant lastClose = marketCandles.stream().map(CandleEvent::closeTime).max(Instant::compareTo).orElse(null);
        List<TradeEvent> marketTrades = trades.stream()
                .filter(trade -> sameMarket(snapshot, trade.provider(), trade.symbol()))
                .toList();

        Optional<BigDecimal> volatility = lastClose != null && !lastClose.isBefore(minute.minusMillis(1))
                ? realizedVolatility1hPercent(marketCandles) : Optional.empty();
        TradeMetrics tradeMetrics = tradeMetrics5m(marketTrades, computedAt);
        SpreadMetrics spreadMetrics = spread(snapshot);

        return new KpiSnapshot(
                snapshot.schemaVersion(),
                snapshot.provider(),
                snapshot.symbol(),
                snapshot.version(),
                return24hPercent(snapshot).orElse(null),
                spreadMetrics.absolute(),
                spreadMetrics.basisPoints(),
                volatility.orElse(null),
                volatility.isPresent(),
                tradeWindowTruncated ? null : tradeMetrics.aggressionImbalancePercent(),
                tradeWindowTruncated ? null : tradeMetrics.aggressionNotional(),
                tradeWindowTruncated ? null : tradeMetrics.tradeCount(),
                tradeWindowTruncated ? null : tradeMetrics.vwap(),
                computedAt,
                lastClose,
                tradeWindowTruncated
        );
    }

    /** Exact top-of-book spread and spread in basis points around the mid price. */
    public SpreadMetrics spread(MarketSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        BigDecimal bid = snapshot.bidPrice();
        BigDecimal ask = snapshot.askPrice();
        if (!isPositive(bid) || !isPositive(ask) || ask.compareTo(bid) < 0) {
            return new SpreadMetrics(null, null);
        }
        BigDecimal absolute = ask.subtract(bid, MATH_CONTEXT);
        BigDecimal mid = ask.add(bid, MATH_CONTEXT).divide(BigDecimal.valueOf(2), MATH_CONTEXT);
        BigDecimal basisPoints = absolute.divide(mid, MATH_CONTEXT)
                .multiply(BigDecimal.valueOf(10_000), MATH_CONTEXT);
        return new SpreadMetrics(normalize(absolute), normalize(basisPoints));
    }

    /** R24h = 100 * (last/open - 1), using values from the same snapshot. */
    public Optional<BigDecimal> return24hPercent(MarketSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        BigDecimal lastPrice = snapshot.lastPrice();
        BigDecimal openPrice = snapshot.openPrice24h();
        if (!isPositive(lastPrice) || !isPositive(openPrice)) {
            return Optional.empty();
        }

        BigDecimal percent = lastPrice.divide(openPrice, MATH_CONTEXT)
                .subtract(BigDecimal.ONE, MATH_CONTEXT)
                .multiply(ONE_HUNDRED, MATH_CONTEXT);
        return Optional.of(normalize(percent));
    }

    /**
     * Calculates 100 * sqrt(sum(log(Ci / Ci-1)^2)) from the latest exactly 61
     * distinct, closed and consecutive one-minute candles.
     */
    public Optional<BigDecimal> realizedVolatility1hPercent(Collection<CandleEvent> candles) {
        Objects.requireNonNull(candles, "candles");

        List<CandleEvent> ordered = latestDistinctClosedOneMinuteCandles(candles);
        if (ordered.size() < VOLATILITY_CANDLE_COUNT) {
            return Optional.empty();
        }

        List<CandleEvent> window = ordered.subList(
                ordered.size() - VOLATILITY_CANDLE_COUNT,
                ordered.size()
        );
        double squaredLogReturns = 0.0d;

        for (int index = 1; index < window.size(); index++) {
            CandleEvent previous = window.get(index - 1);
            CandleEvent current = window.get(index);
            if (!Duration.between(previous.openTime(), current.openTime()).equals(VOLATILITY_INTERVAL)
                    || !isPositive(previous.closePrice())
                    || !isPositive(current.closePrice())) {
                return Optional.empty();
            }

            double logReturn = Math.log(
                    current.closePrice().doubleValue() / previous.closePrice().doubleValue()
            );
            if (!Double.isFinite(logReturn)) {
                return Optional.empty();
            }
            squaredLogReturns += logReturn * logReturn;
        }

        return Optional.of(normalize(BigDecimal.valueOf(ONE_HUNDRED.doubleValue()
                * Math.sqrt(squaredLogReturns))));
    }

    /**
     * Aggregates valid, distinct trades in the event-time interval
     * (asOf - 5 minutes, asOf]. buyerMaker=false is aggressive buy and
     * buyerMaker=true is aggressive sell.
     */
    public TradeMetrics tradeMetrics5m(Collection<TradeEvent> trades, Instant asOf) {
        Objects.requireNonNull(trades, "trades");
        Objects.requireNonNull(asOf, "asOf");

        Instant exclusiveCutoff = asOf.minus(TRADE_WINDOW);
        Map<TradeIdentity, TradeEvent> distinctTrades = new HashMap<>();

        for (TradeEvent trade : trades) {
            if (trade == null
                    || !trade.sourceEventTime().isAfter(exclusiveCutoff)
                    || trade.sourceEventTime().isAfter(asOf)
                    || !isPositive(trade.price())
                    || !isPositive(trade.quantity())) {
                continue;
            }

            TradeIdentity identity = new TradeIdentity(trade.provider(), trade.symbol(), trade.tradeId());
            distinctTrades.merge(identity, trade, KpiEngine::newerTrade);
        }

        BigDecimal aggressiveBuy = BigDecimal.ZERO;
        BigDecimal aggressiveSell = BigDecimal.ZERO;
        BigDecimal totalQuantity = BigDecimal.ZERO;

        for (TradeEvent trade : distinctTrades.values()) {
            BigDecimal notional = trade.notional();
            totalQuantity = totalQuantity.add(trade.quantity(), MATH_CONTEXT);
            if (trade.buyerMaker()) {
                aggressiveSell = aggressiveSell.add(notional, MATH_CONTEXT);
            } else {
                aggressiveBuy = aggressiveBuy.add(notional, MATH_CONTEXT);
            }
        }

        BigDecimal totalNotional = aggressiveBuy.add(aggressiveSell, MATH_CONTEXT);
        BigDecimal imbalance = null;
        BigDecimal vwap = null;
        if (totalNotional.signum() > 0) {
            imbalance = normalize(aggressiveBuy.subtract(aggressiveSell, MATH_CONTEXT)
                    .divide(totalNotional, MATH_CONTEXT)
                    .multiply(ONE_HUNDRED, MATH_CONTEXT));
        }
        if (totalQuantity.signum() > 0) {
            vwap = normalize(totalNotional.divide(totalQuantity, MATH_CONTEXT));
        }

        return new TradeMetrics(
                imbalance,
                normalize(totalNotional),
                distinctTrades.size(),
                vwap
        );
    }

    private static List<CandleEvent> latestDistinctClosedOneMinuteCandles(
            Collection<CandleEvent> candles
    ) {
        Map<Instant, CandleEvent> distinctByOpenTime = new HashMap<>();
        for (CandleEvent candle : candles) {
            if (candle == null || !candle.closed() || !"1m".equals(candle.interval())) {
                continue;
            }
            distinctByOpenTime.merge(candle.openTime(), candle, KpiEngine::newerCandle);
        }

        List<CandleEvent> ordered = new ArrayList<>(distinctByOpenTime.values());
        ordered.sort(Comparator.comparing(CandleEvent::openTime));
        return ordered;
    }

    private static CandleEvent newerCandle(CandleEvent left, CandleEvent right) {
        int sequenceComparison = Long.compare(left.sourceSequence(), right.sourceSequence());
        if (sequenceComparison != 0) {
            return sequenceComparison > 0 ? left : right;
        }
        return left.sourceEventTime().isAfter(right.sourceEventTime()) ? left : right;
    }

    private static TradeEvent newerTrade(TradeEvent left, TradeEvent right) {
        return left.sourceEventTime().isAfter(right.sourceEventTime()) ? left : right;
    }

    private static boolean sameMarket(MarketSnapshot snapshot, String provider, String symbol) {
        return snapshot.provider().equals(provider) && snapshot.symbol().equals(symbol);
    }

    private static boolean isPositive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private static BigDecimal normalize(BigDecimal value) {
        if (value.signum() == 0) {
            return BigDecimal.ZERO.setScale(OUTPUT_SCALE, RoundingMode.HALF_UP);
        }
        return value.setScale(OUTPUT_SCALE, RoundingMode.HALF_UP);
    }

    private record TradeIdentity(String provider, String symbol, long tradeId) {
    }

    public record TradeMetrics(
            BigDecimal aggressionImbalancePercent,
            BigDecimal aggressionNotional,
            long tradeCount,
            BigDecimal vwap
    ) {
    }

    public record SpreadMetrics(BigDecimal absolute, BigDecimal basisPoints) {
    }
}
