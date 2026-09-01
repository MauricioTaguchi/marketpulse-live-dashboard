package com.mauricio.marketpulse.marketdata.infrastructure.binance;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.application.KpiService;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.observability.MarketMetrics;
import com.mauricio.marketpulse.observability.SystemStatusService;
import com.mauricio.marketpulse.persistence.CandleRepository;
import com.mauricio.marketpulse.realtime.RealtimePublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MarketHistoryBootstrapTest {

    private BinanceRestClient restClient;
    private CandleRepository candleRepository;
    private MarketMetrics metrics;
    private KpiService kpiService;
    private SystemStatusService statusService;
    private RealtimePublisher realtimePublisher;
    private MarketHistoryBootstrap bootstrap;

    @BeforeEach
    void setUp() {
        MarketPulseProperties properties = new MarketPulseProperties();
        properties.setSymbols(List.of("BTCUSDT"));
        properties.setBootstrapLimit(73);
        restClient = mock(BinanceRestClient.class);
        candleRepository = mock(CandleRepository.class);
        metrics = mock(MarketMetrics.class);
        kpiService = mock(KpiService.class);
        statusService = mock(SystemStatusService.class);
        realtimePublisher = mock(RealtimePublisher.class);
        bootstrap = new MarketHistoryBootstrap(
                restClient,
                candleRepository,
                properties,
                metrics,
                kpiService,
                statusService,
                realtimePublisher
        );
    }

    @Test
    void reconciliationUsesConfiguredWindowAndUpdatesAllDownstreamState() {
        CandleEvent first = candleAt("2026-08-31T12:00:00Z", true);
        CandleEvent latest = candleAt("2026-08-31T12:01:00Z", true);
        CandleEvent stillOpen = candleAt("2026-08-31T12:02:00Z", false);
        List<CandleEvent> closedCandles = List.of(first, latest);

        when(restClient.fetchLatestCandles("BTCUSDT", "1m", 73))
                .thenReturn(List.of(first, latest, stillOpen));
        when(candleRepository.upsertClosedCandles(closedCandles)).thenReturn(2);

        bootstrap.reconcileRecentCandles();

        verify(restClient).fetchLatestCandles("BTCUSDT", "1m", 73);
        verify(candleRepository).upsertClosedCandles(closedCandles);
        verify(candleRepository).upsertClosedAndCheckpoint(latest);
        verify(kpiService).onCandle(first);
        verify(kpiService).onCandle(latest);
        verify(statusService).candleObserved(first);
        verify(statusService).candleObserved(latest);
        verify(realtimePublisher).publishCandle(first);
        verify(realtimePublisher).publishCandle(latest);
        verify(statusService).persistenceHealthy();
        verify(metrics).bootstrappedCandles(2);
    }

    @Test
    void reconciliationRecordsFailuresWithoutUpdatingOtherState() {
        when(restClient.fetchLatestCandles("BTCUSDT", "1m", 73))
                .thenThrow(new BinanceRestClient.BinanceRestException("unavailable"));

        bootstrap.reconcileRecentCandles();

        verify(metrics).persistenceFailure();
        verify(statusService).degraded();
        verifyNoInteractions(candleRepository, kpiService);
    }

    @Test
    void reconciliationPublishesOnlyCandlesMissingFromDurableHistory() {
        CandleEvent existing = candleAt("2026-08-31T12:00:00Z", true);
        CandleEvent missing = candleAt("2026-08-31T12:01:00Z", true);
        when(candleRepository.findLatest("BINANCE", "BTCUSDT", "1m", 73))
                .thenReturn(List.of(existing));
        when(restClient.fetchLatestCandles("BTCUSDT", "1m", 73))
                .thenReturn(List.of(existing, missing));

        bootstrap.reconcileRecentCandles();

        verify(realtimePublisher, org.mockito.Mockito.never()).publishCandle(existing);
        verify(realtimePublisher).publishCandle(missing);
    }

    private static CandleEvent candleAt(String openTime, boolean closed) {
        Instant open = Instant.parse(openTime);
        Instant close = open.plusSeconds(59);
        return new CandleEvent(
                "BINANCE",
                "BTCUSDT",
                "1m",
                open,
                close,
                new BigDecimal("100.00"),
                new BigDecimal("102.00"),
                new BigDecimal("99.00"),
                new BigDecimal("101.00"),
                new BigDecimal("5.00"),
                new BigDecimal("505.00"),
                new BigDecimal("250.00"),
                10,
                100,
                closed,
                close,
                close.plusMillis(10)
        );
    }
}
