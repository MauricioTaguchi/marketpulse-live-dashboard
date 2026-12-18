package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.DataStatus;
import com.mauricio.marketpulse.marketdata.domain.KpiSnapshot;
import com.mauricio.marketpulse.marketdata.domain.MarketSnapshot;
import com.mauricio.marketpulse.marketdata.domain.TradeEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KpiEngineTest {

    private static final Instant BASE_TIME = Instant.parse("2026-08-31T12:00:00Z");
    private final KpiEngine engine = new KpiEngine();

    @Test
    void calculatesReturnFromLastAndOpenPricesInSnapshot() {
        MarketSnapshot snapshot = snapshot(new BigDecimal("110"), new BigDecimal("100"));

        assertEquals(
                new BigDecimal("10.00000000"),
                engine.return24hPercent(snapshot).orElseThrow()
        );
    }

    @Test
    void calculatesRealizedVolatilityFromExactlySixtyReturns() {
        List<CandleEvent> candles = consecutiveCandles(61);

        BigDecimal result = engine.realizedVolatility1hPercent(candles).orElseThrow();
        double expected = 100.0d * Math.sqrt(60.0d) * Math.log(2.0d);

        assertEquals(expected, result.doubleValue(), 0.000001d);
    }

    @Test
    void leavesVolatilityUnavailableForMissingCandleOrIncompleteCoverage() {
        assertTrue(engine.realizedVolatility1hPercent(consecutiveCandles(60)).isEmpty());

        List<CandleEvent> withGap = new ArrayList<>();
        for (int index = 0; index < 61; index++) {
            int minute = index < 30 ? index : index + 1;
            withGap.add(candle(minute, BigDecimal.valueOf(100L + index), true, "1m"));
        }
        assertTrue(engine.realizedVolatility1hPercent(withGap).isEmpty());
    }

    @Test
    void calculatesAfiAndVwapFromTradesInsideEventTimeWindow() {
        Instant asOf = BASE_TIME;
        List<TradeEvent> trades = List.of(
                trade(1, "100", "2", false, asOf.minus(4, ChronoUnit.MINUTES)),
                trade(2, "110", "1", true, asOf.minus(1, ChronoUnit.MINUTES)),
                trade(3, "999", "10", false, asOf.minus(5, ChronoUnit.MINUTES)),
                trade(4, "999", "10", false, asOf.plusMillis(1))
        );

        KpiEngine.TradeMetrics metrics = engine.tradeMetrics5m(trades, asOf);

        assertEquals(new BigDecimal("29.03225806"), metrics.aggressionImbalancePercent());
        assertEquals(new BigDecimal("310.00000000"), metrics.aggressionNotional());
        assertEquals(2, metrics.tradeCount());
        assertEquals(new BigDecimal("103.33333333"), metrics.vwap());
    }

    @Test
    void buildsExistingKpiSnapshotContractAndSignalsCoverage() {
        MarketSnapshot market = snapshot(new BigDecimal("110"), new BigDecimal("100"));
        List<TradeEvent> trades = List.of(
                trade(1, "100", "1", false, BASE_TIME.minusSeconds(1))
        );

        KpiSnapshot result = engine.compute(market, consecutiveCandles(61), trades, BASE_TIME);

        assertEquals(7, result.version());
        assertEquals(new BigDecimal("1.00000000"), result.spreadAbsolute());
        assertEquals(new BigDecimal("90.90909091"), result.spreadBps());
        assertTrue(result.volatilityCoverageComplete());
        assertEquals(new BigDecimal("100.00000000"), result.aggressionImbalance5mPercent());
        assertEquals(new BigDecimal("100.00000000"), result.vwap5m());
    }

    @Test
    void coverageExpiresAtTheNextMinuteAndReportsTheLastActualClose() {
        MarketSnapshot market = snapshot(BigDecimal.TEN, BigDecimal.TEN);
        List<CandleEvent> candles = consecutiveCandles(61);
        Instant close = BASE_TIME.minusMillis(1);
        KpiSnapshot fresh = engine.compute(market, candles, List.of(), BASE_TIME.plusSeconds(59));
        assertTrue(fresh.volatilityCoverageComplete());
        assertEquals(close, fresh.volatilityAsOf());
        for (long minutes : List.of(1L, 119L)) {
            KpiSnapshot stale = engine.compute(market, candles, List.of(), BASE_TIME.plusSeconds(minutes * 60));
            assertFalse(stale.volatilityCoverageComplete());
            assertNull(stale.realizedVolatility1hPercent());
            assertEquals(close, stale.volatilityAsOf());
        }
        assertFalse(engine.compute(market, candles, List.of(), BASE_TIME.minusSeconds(1))
                .volatilityCoverageComplete());
    }

    @Test
    void returnsUnavailableValuesForInvalidDenominators() {
        MarketSnapshot invalid = snapshot(BigDecimal.ZERO, BigDecimal.ZERO);
        KpiSnapshot result = engine.compute(invalid, List.of(), List.of(), BASE_TIME);

        assertTrue(engine.return24hPercent(invalid).isEmpty());
        assertNull(result.return24hPercent());
        assertNull(result.realizedVolatility1hPercent());
        assertFalse(result.volatilityCoverageComplete());
        assertNull(result.aggressionImbalance5mPercent());
        assertNull(result.vwap5m());
        assertEquals(new BigDecimal("0.00000000"), result.aggressionNotional5m());
    }

    private static MarketSnapshot snapshot(BigDecimal last, BigDecimal open) {
        return new MarketSnapshot(
                1,
                "BINANCE",
                "BTCUSDT",
                7,
                last,
                new BigDecimal("109.5"),
                new BigDecimal("110.5"),
                open,
                null,
                new BigDecimal("999"),
                null,
                null,
                null,
                null,
                BASE_TIME,
                BASE_TIME,
                DataStatus.LIVE
        );
    }

    private static List<CandleEvent> consecutiveCandles(int count) {
        List<CandleEvent> candles = new ArrayList<>();
        BigDecimal close = BigDecimal.valueOf(100);
        for (int index = 0; index < count; index++) {
            candles.add(candle(index, close, true, "1m"));
            close = close.multiply(BigDecimal.valueOf(2));
        }
        return candles;
    }

    private static CandleEvent candle(int minute, BigDecimal close, boolean closed, String interval) {
        Instant openTime = BASE_TIME.minus(61, ChronoUnit.MINUTES).plus(minute, ChronoUnit.MINUTES);
        return new CandleEvent(
                "BINANCE",
                "BTCUSDT",
                interval,
                openTime,
                openTime.plus(1, ChronoUnit.MINUTES).minusMillis(1),
                close,
                close,
                close,
                close,
                BigDecimal.ONE,
                close,
                null,
                1,
                minute,
                closed,
                openTime.plus(1, ChronoUnit.MINUTES),
                openTime.plus(1, ChronoUnit.MINUTES).plusMillis(1)
        );
    }

    private static TradeEvent trade(
            long id,
            String price,
            String quantity,
            boolean buyerMaker,
            Instant eventTime
    ) {
        return new TradeEvent(
                "BINANCE",
                "BTCUSDT",
                id,
                new BigDecimal(price),
                new BigDecimal(quantity),
                buyerMaker,
                eventTime,
                eventTime.plusMillis(1)
        );
    }
}
