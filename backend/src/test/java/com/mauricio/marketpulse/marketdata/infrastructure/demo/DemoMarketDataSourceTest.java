package com.mauricio.marketpulse.marketdata.infrastructure.demo;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.application.EventOrderGuard;
import com.mauricio.marketpulse.marketdata.application.ForecastEngine;
import com.mauricio.marketpulse.marketdata.domain.ForecastStatus;
import com.mauricio.marketpulse.marketdata.application.MarketEventHandler;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.MarketEvent;
import com.mauricio.marketpulse.observability.MarketMetrics;
import com.mauricio.marketpulse.observability.SystemStatusService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class DemoMarketDataSourceTest {

    private static final Instant CURRENT_MINUTE = Instant.parse("2026-09-01T18:00:00Z");

    @Test
    void generatesDeterministicValidConsecutiveClosedHistoryWithoutFutureCandles() {
        List<CandleEvent> first = DemoMarketDataSource.generateHistory(
                "BTCUSDT",
                new BigDecimal("68000.00"),
                CURRENT_MINUTE,
                DemoMarketDataSource.DEMO_HISTORY_CANDLE_COUNT
        );
        List<CandleEvent> second = DemoMarketDataSource.generateHistory(
                "BTCUSDT",
                new BigDecimal("68000.00"),
                CURRENT_MINUTE,
                DemoMarketDataSource.DEMO_HISTORY_CANDLE_COUNT
        );

        assertEquals(first, second);
        assertEquals(500, first.size());
        assertEquals(CURRENT_MINUTE.minus(500, ChronoUnit.MINUTES), first.get(0).openTime());
        assertEquals(CURRENT_MINUTE.minus(1, ChronoUnit.MINUTES), first.get(499).openTime());
        assertEquals(CURRENT_MINUTE.minusMillis(1), first.get(499).closeTime());

        for (int index = 0; index < first.size(); index++) {
            CandleEvent candle = first.get(index);
            assertEquals("DEMO", candle.provider());
            assertEquals("BTCUSDT", candle.symbol());
            assertEquals("1m", candle.interval());
            assertTrue(candle.closed());
            assertFalse(candle.closeTime().isAfter(CURRENT_MINUTE));
            assertEquals(candle.closeTime(), candle.sourceEventTime());
            assertTrue(candle.openPrice().signum() > 0);
            assertTrue(candle.closePrice().signum() > 0);
            assertTrue(candle.highPrice().compareTo(candle.openPrice()) >= 0);
            assertTrue(candle.highPrice().compareTo(candle.closePrice()) >= 0);
            assertTrue(candle.lowPrice().compareTo(candle.openPrice()) <= 0);
            assertTrue(candle.lowPrice().compareTo(candle.closePrice()) <= 0);
            assertTrue(candle.baseVolume().signum() > 0);
            assertTrue(candle.quoteVolume().signum() > 0);
            assertTrue(candle.takerBuyQuoteVolume().signum() > 0);
            assertTrue(candle.takerBuyQuoteVolume().compareTo(candle.quoteVolume()) < 0);
            assertTrue(candle.tradeCount() > 0);

            if (index > 0) {
                CandleEvent previous = first.get(index - 1);
                assertEquals(previous.openTime().plus(1, ChronoUnit.MINUTES), candle.openTime());
                assertEquals(previous.closePrice(), candle.openPrice());
                assertTrue(candle.lastTradeId() > previous.lastTradeId());
            }
        }
    }

    @Test
    void demoHistorySupportsBothHorizonsAtTheMinimumAndDefaultLengths() {
        var config = new MarketPulseProperties().getForecast();
        assertEquals(300, config.getMinimumHistory());
        for (int count : List.of(config.getMinimumHistory(), config.getHistoryLimit())) {
            var candles = DemoMarketDataSource.generateHistory(
                    "BTCUSDT", BigDecimal.valueOf(68_000), CURRENT_MINUTE, count);
            var result = new ForecastEngine().forecast("DEMO", "BTCUSDT", candles,
                    CURRENT_MINUTE, config.getMinimumHistory(), config.getMaxDataAge());
            assertEquals(ForecastStatus.READY, result.status());
            assertEquals(2, result.forecasts().size());
            assertTrue(result.forecasts().stream().allMatch(point -> point.backtest().samples() >= 20));
        }
    }

    @Test
    void overlappingWindowsContainIdenticalCandlesForTheSameAbsoluteOpenTime() {
        List<CandleEvent> earlierWindow = DemoMarketDataSource.generateHistory(
                "ETHUSDT",
                new BigDecimal("3500.00"),
                CURRENT_MINUTE,
                500
        );
        List<CandleEvent> laterWindow = DemoMarketDataSource.generateHistory(
                "ETHUSDT",
                new BigDecimal("3500.00"),
                CURRENT_MINUTE.plus(120, ChronoUnit.MINUTES),
                500
        );
        Map<Instant, CandleEvent> earlierByOpenTime = earlierWindow.stream()
                .collect(Collectors.toMap(CandleEvent::openTime, candle -> candle));

        List<CandleEvent> overlap = laterWindow.stream()
                .filter(candle -> earlierByOpenTime.containsKey(candle.openTime()))
                .toList();

        assertEquals(380, overlap.size());
        overlap.forEach(candle -> assertEquals(earlierByOpenTime.get(candle.openTime()), candle));
    }

    @Test
    void honorsConfiguredHistoryCountAndAdvancesTheAcceptedLiveCandleSequence() throws InterruptedException {
        MarketPulseProperties properties = new MarketPulseProperties();
        properties.setSymbols(List.of("BTCUSDT"));
        properties.getForecast().setHistoryLimit(750);
        List<MarketEvent> events = new CopyOnWriteArrayList<>();
        CountDownLatch liveCandleReceived = new CountDownLatch(1);
        EventOrderGuard orderGuard = new EventOrderGuard();
        MarketEventHandler handler = event -> {
            if (!orderGuard.accept(event)) {
                return;
            }
            events.add(event);
            if (event instanceof CandleEvent candle && !candle.closed()) {
                liveCandleReceived.countDown();
            }
        };
        DemoMarketDataSource source = new DemoMarketDataSource(
                properties,
                handler,
                mock(SystemStatusService.class),
                mock(MarketMetrics.class)
        );

        source.start();
        try {
            assertTrue(liveCandleReceived.await(2, TimeUnit.SECONDS));
        } finally {
            source.stop();
        }

        int configuredHistoryCount = properties.getForecast().getHistoryLimit();
        long leadingClosedCandles = events.stream()
                .takeWhile(event -> event instanceof CandleEvent candle && candle.closed())
                .count();
        assertEquals(configuredHistoryCount, leadingClosedCandles);

        List<MarketEvent> seedPrefix = events.subList(0, configuredHistoryCount);
        assertTrue(seedPrefix.stream().allMatch(event -> event instanceof CandleEvent candle && candle.closed()));
        CandleEvent lastSeed = (CandleEvent) seedPrefix.get(seedPrefix.size() - 1);
        CandleEvent firstLiveCandle = events.stream()
                .skip(configuredHistoryCount)
                .filter(CandleEvent.class::isInstance)
                .map(CandleEvent.class::cast)
                .filter(candle -> !candle.closed())
                .findFirst()
                .orElseThrow();

        assertEquals(lastSeed.closePrice(), firstLiveCandle.openPrice());
        assertEquals(lastSeed.closeTime().plusMillis(1), firstLiveCandle.openTime());
        assertTrue(firstLiveCandle.lastTradeId() > lastSeed.lastTradeId());
    }
}
