package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.DataStatus;
import com.mauricio.marketpulse.marketdata.domain.MarketSnapshot;
import com.mauricio.marketpulse.marketdata.domain.TradeEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KpiServiceTest {

    private static final Instant BASE_TIME = Instant.parse("2026-08-31T12:00:00Z");

    @Test
    void boundsCandlesAndDeduplicatesTheirOpenTime() {
        KpiService service = service(100);
        for (int minute = 0; minute < 65; minute++) {
            assertTrue(service.onCandle(candle(minute, minute, BASE_TIME.plusSeconds(minute))));
        }

        assertEquals(61, service.retainedCandleCount("BINANCE", "BTCUSDT"));
        assertFalse(service.onCandle(candle(64, 64, BASE_TIME.plusSeconds(64))));
        assertTrue(service.onCandle(candle(64, 64, BASE_TIME.plusSeconds(65))));
        assertEquals(61, service.retainedCandleCount("BINANCE", "BTCUSDT"));
    }

    @Test
    void boundsDeduplicatesAndExpiresTradesUsingEventTime() {
        KpiService service = service(3);
        service.onSnapshot(snapshot(BASE_TIME));

        assertTrue(service.onTrade(trade(1, BASE_TIME.minusSeconds(240))));
        assertTrue(service.onTrade(trade(2, BASE_TIME.minusSeconds(180))));
        assertTrue(service.onTrade(trade(3, BASE_TIME.minusSeconds(120))));
        assertTrue(service.onTrade(trade(4, BASE_TIME.minusSeconds(60))));
        assertFalse(service.onTrade(trade(4, BASE_TIME.minusSeconds(60))));
        assertEquals(3, service.retainedTradeCount("BINANCE", "BTCUSDT"));
        assertEquals(3, service.current("BINANCE", "BTCUSDT", BASE_TIME)
                .orElseThrow().tradeCount5m());

        service.pruneAt(BASE_TIME.plusSeconds(301));
        assertEquals(0, service.retainedTradeCount("BINANCE", "BTCUSDT"));
    }

    private static KpiService service(int maxTrades) {
        return new KpiService(
                new KpiEngine(),
                Clock.fixed(BASE_TIME, ZoneOffset.UTC),
                10,
                61,
                maxTrades
        );
    }

    private static MarketSnapshot snapshot(Instant eventTime) {
        return new MarketSnapshot(
                1,
                "BINANCE",
                "BTCUSDT",
                1,
                BigDecimal.valueOf(101),
                new BigDecimal("100.9"),
                new BigDecimal("101.1"),
                BigDecimal.valueOf(100),
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.valueOf(102),
                BigDecimal.valueOf(99),
                BigDecimal.TEN,
                BigDecimal.valueOf(1_000),
                eventTime,
                eventTime,
                DataStatus.LIVE
        );
    }

    private static TradeEvent trade(long id, Instant eventTime) {
        return new TradeEvent(
                "BINANCE",
                "BTCUSDT",
                id,
                BigDecimal.valueOf(100),
                BigDecimal.ONE,
                false,
                eventTime,
                eventTime.plusMillis(1)
        );
    }

    private static CandleEvent candle(int minute, long sequence, Instant eventTime) {
        Instant openTime = BASE_TIME.plusSeconds(60L * minute);
        return new CandleEvent(
                "BINANCE",
                "BTCUSDT",
                "1m",
                openTime,
                openTime.plusSeconds(60).minusMillis(1),
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(101),
                BigDecimal.valueOf(99),
                BigDecimal.valueOf(100),
                BigDecimal.ONE,
                BigDecimal.valueOf(100),
                null,
                1,
                sequence,
                true,
                eventTime,
                eventTime.plusMillis(1)
        );
    }
}
