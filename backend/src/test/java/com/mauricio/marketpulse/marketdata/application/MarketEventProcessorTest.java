package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.observability.MarketMetrics;
import com.mauricio.marketpulse.observability.SystemStatusService;
import com.mauricio.marketpulse.persistence.CandleRepository;
import com.mauricio.marketpulse.persistence.HotStateStore;
import com.mauricio.marketpulse.realtime.RealtimePublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class MarketEventProcessorTest {

    private static final Instant OPEN_TIME = Instant.parse("2026-08-31T12:00:00Z");

    @Mock
    private CandleRepository candleRepository;
    @Mock
    private HotStateStore hotStateStore;
    @Mock
    private KpiService kpiService;
    @Mock
    private RealtimePublisher realtimePublisher;
    @Mock
    private SystemStatusService statusService;
    @Mock
    private MarketMetrics metrics;

    private EventOrderGuard orderGuard;
    private MarketEventProcessor processor;

    @BeforeEach
    void setUp() {
        MarketPulseProperties properties = new MarketPulseProperties();
        properties.setSymbols(List.of("BTCUSDT"));
        orderGuard = new EventOrderGuard();
        processor = new MarketEventProcessor(
                orderGuard,
                candleRepository,
                hotStateStore,
                kpiService,
                realtimePublisher,
                statusService,
                metrics,
                properties
        );
    }

    @Test
    void retriesClosedCandleAfterPersistenceFailureBeforeAdvancingOrderCursor() {
        CandleEvent candle = closedCandle();
        doThrow(new IllegalStateException("database unavailable"))
                .doNothing()
                .when(candleRepository).upsertClosedAndCheckpoint(candle);

        processor.handle(candle);

        assertEquals(0, orderGuard.trackedStreamCount());
        verify(realtimePublisher, never()).publishCandle(candle);
        verify(kpiService, never()).onCandle(candle);

        processor.handle(candle);

        assertEquals(1, orderGuard.trackedStreamCount());
        verify(candleRepository, times(2)).upsertClosedAndCheckpoint(candle);
        verify(kpiService).onCandle(candle);
        verify(realtimePublisher).publishCandle(candle);
        verify(metrics).persistenceFailure();
        verify(statusService).degraded();
        verify(statusService).persistenceHealthy();
    }

    @Test
    void persistsOlderClosedCandleWithoutRepublishingAfterCursorAdvanced() {
        CandleEvent newer = closedCandle(OPEN_TIME.plusSeconds(60), 43);
        CandleEvent older = closedCandle();

        processor.handle(newer);
        processor.handle(older);

        verify(candleRepository).upsertClosedAndCheckpoint(newer);
        verify(candleRepository).upsertClosedAndCheckpoint(older);
        verify(realtimePublisher).publishCandle(newer);
        verify(realtimePublisher, never()).publishCandle(older);
        verify(kpiService, never()).onCandle(older);
        verify(metrics).duplicate();
    }

    private static CandleEvent closedCandle() {
        return closedCandle(OPEN_TIME, 42);
    }

    private static CandleEvent closedCandle(Instant openTime, long lastTradeId) {
        return new CandleEvent(
                "BINANCE",
                "BTCUSDT",
                "1m",
                openTime,
                openTime.plusSeconds(60).minusMillis(1),
                new BigDecimal("100.00"),
                new BigDecimal("101.00"),
                new BigDecimal("99.00"),
                new BigDecimal("100.50"),
                new BigDecimal("10.00"),
                new BigDecimal("1005.00"),
                new BigDecimal("500.00"),
                10,
                lastTradeId,
                true,
                openTime.plusSeconds(60),
                openTime.plusSeconds(60).plusMillis(1)
        );
    }
}
