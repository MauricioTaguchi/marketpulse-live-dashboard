package com.mauricio.marketpulse.observability;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.TradeEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SystemStatusServiceTest {

    private static final Instant BASE_TIME = Instant.parse("2026-08-31T12:00:00Z");

    @Test
    void exposesBoundedRateFreshnessCountAndLatencyPercentilePerStream() {
        MutableClock clock = new MutableClock(BASE_TIME);
        SystemStatusService service = new SystemStatusService(clock, List.of("BTCUSDT"));
        service.connected("BINANCE", false);

        for (int index = 1; index <= 20; index++) {
            Instant sourceTime = clock.instant().minusMillis(index);
            service.eventReceived(trade(index, sourceTime, sourceTime.plusMillis(index)));
        }

        SystemStatusSnapshot snapshot = service.snapshot();
        StreamStatusSnapshot trade = snapshot.streams().get("BTCUSDT:trade");

        assertEquals(20, trade.receivedEvents());
        assertEquals(20.0d, trade.eventsPerSecond());
        assertEquals(0.001d, trade.freshnessSeconds());
        assertEquals("HEALTHY", trade.state());
        assertEquals(20.0d, snapshot.throughput());
        assertEquals(19.0d, snapshot.latencyP95Ms());

        clock.advance(Duration.ofSeconds(11));
        SystemStatusSnapshot expired = service.snapshot();
        assertEquals(0.0d, expired.throughput());
        assertEquals(11.001d, expired.streams().get("BTCUSDT:trade").freshnessSeconds());
    }

    @Test
    void slowEventsStillCountAfterThirtyThousandArrivalsUntilTheirSecondsExpire() {
        MutableClock clock = new MutableClock(BASE_TIME);
        SystemStatusService service = new SystemStatusService(clock, List.of("BTCUSDT"));
        for (int i = 0; i < 30_000; i++) {
            Instant received = clock.instant();
            service.eventReceived(trade(i, received.minusMillis(i < 6_000 ? 2_000 : 10), received));
            clock.advance(Duration.ofMillis(10));
        }
        assertEquals(2_000.0d, service.snapshot().latencyP95Ms());
        clock.advance(Duration.ofMinutes(1));
        assertEquals(10.0d, service.snapshot().latencyP95Ms());
        clock.advance(Duration.ofMinutes(4));
        assertEquals(0.0d, service.snapshot().latencyP95Ms());
    }

    @Test
    void computesOneHourCandleCoverageFromUniqueClosedMinutes() {
        MutableClock clock = new MutableClock(BASE_TIME.plus(Duration.ofMinutes(14).plusSeconds(30)));
        SystemStatusService service = new SystemStatusService(clock, List.of("BTCUSDT"));
        service.connected("BINANCE", false);

        service.eventReceived(candle(10));
        service.eventReceived(candle(11));
        service.eventReceived(candle(11));
        service.eventReceived(candle(13));

        assertEquals(5.0d, service.snapshot().candleCoverage1h());
    }

    @Test
    void countsAllConfiguredPairsEvenBeforeTheirFirstCandleAndAfterTheirHistoryExpires() {
        MutableClock clock = new MutableClock(BASE_TIME.plus(Duration.ofMinutes(60)));
        SystemStatusService service = new SystemStatusService(clock, List.of("BTCUSDT", "ETHUSDT"));
        for (int minute = 0; minute < 60; minute++) {
            service.candleObserved(candle(minute));
        }
        assertEquals(50.0d, service.snapshot().candleCoverage1h());

        service.candleObserved(candle("ETHUSDT", 0));
        assertEquals(50.83d, service.snapshot().candleCoverage1h());
        clock.advance(Duration.ofMinutes(1));
        service.candleObserved(candle(60));
        assertEquals(50.0d, service.snapshot().candleCoverage1h());

        service.candleObserved(candle("ETHUSDT", 60));
        assertEquals(50.83d, service.snapshot().candleCoverage1h());
        clock.advance(Duration.ofHours(1));
        assertEquals(0.0d, service.snapshot().candleCoverage1h());
    }

    @Test
    void countsOneReconnectPerStateTransitionAndExpiresItAfterTwentyFourHours() {
        MutableClock clock = new MutableClock(BASE_TIME);
        SystemStatusService service = new SystemStatusService(clock, List.of("BTCUSDT"));

        service.bootstrapping("BINANCE");
        service.reconnecting("BINANCE");
        assertEquals(0, service.snapshot().reconnects24h());

        service.connected("BINANCE", false);
        service.reconnecting("BINANCE");
        service.reconnecting("BINANCE");
        assertEquals(1, service.snapshot().reconnects24h());

        service.connected("BINANCE", false);
        service.reconnecting("BINANCE");
        assertEquals(2, service.snapshot().reconnects24h());

        clock.advance(Duration.ofHours(24).plusMillis(1));
        assertEquals(0, service.snapshot().reconnects24h());
    }

    private static TradeEvent trade(long id, Instant sourceTime, Instant receivedAt) {
        return new TradeEvent(
                "BINANCE",
                "BTCUSDT",
                id,
                BigDecimal.valueOf(68_000),
                BigDecimal.ONE,
                false,
                sourceTime,
                receivedAt
        );
    }

    private static CandleEvent candle(int minute) {
        return candle("BTCUSDT", minute);
    }

    private static CandleEvent candle(String symbol, int minute) {
        Instant openTime = BASE_TIME.plus(Duration.ofMinutes(minute));
        return new CandleEvent(
                "BINANCE",
                symbol,
                "1m",
                openTime,
                openTime.plusSeconds(60).minusMillis(1),
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(101),
                BigDecimal.valueOf(99),
                BigDecimal.valueOf(100),
                BigDecimal.ONE,
                BigDecimal.valueOf(100),
                BigDecimal.ZERO,
                1,
                minute,
                true,
                openTime.plusSeconds(60),
                openTime.plusSeconds(60).plusMillis(1)
        );
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
