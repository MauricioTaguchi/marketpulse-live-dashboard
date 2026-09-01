package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.domain.ForecastDataQuality;
import com.mauricio.marketpulse.marketdata.domain.ForecastSnapshot;
import com.mauricio.marketpulse.marketdata.domain.ForecastStatus;
import com.mauricio.marketpulse.observability.SystemStatusService;
import com.mauricio.marketpulse.persistence.HotStateStore;
import com.mauricio.marketpulse.realtime.RealtimePublisher;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LiveBroadcastSchedulerTest {

    @Test
    void isolatesForecastFailureAndContinuesWithTheNextMarket() {
        MarketPulseProperties properties = new MarketPulseProperties();
        properties.setSymbols(List.of("BTCUSDT", "ETHUSDT"));
        ForecastService forecastService = mock(ForecastService.class);
        MarketDataSource dataSource = mock(MarketDataSource.class);
        RealtimePublisher publisher = mock(RealtimePublisher.class);
        ForecastSnapshot ethForecast = unavailable("ETHUSDT");
        when(dataSource.name()).thenReturn("DEMO");
        when(forecastService.current("DEMO", "BTCUSDT"))
                .thenThrow(new IllegalStateException("one market failed"));
        when(forecastService.current("DEMO", "ETHUSDT")).thenReturn(ethForecast);
        LiveBroadcastScheduler scheduler = new LiveBroadcastScheduler(
                properties,
                mock(HotStateStore.class),
                mock(KpiService.class),
                forecastService,
                dataSource,
                publisher,
                mock(SystemStatusService.class)
        );

        scheduler.publishForecasts();

        verify(forecastService).current("DEMO", "BTCUSDT");
        verify(forecastService).current("DEMO", "ETHUSDT");
        verify(publisher).publishForecast(ethForecast);
    }

    private static ForecastSnapshot unavailable(String symbol) {
        Instant now = Instant.parse("2026-09-01T18:00:00Z");
        return new ForecastSnapshot(
                ForecastSnapshot.SCHEMA_VERSION,
                "DEMO",
                symbol,
                ForecastSnapshot.INTERVAL,
                null,
                null,
                ForecastStatus.UNAVAILABLE,
                List.of(),
                new ForecastDataQuality(0, 0, BigDecimal.ZERO, 0),
                now,
                now,
                "Forecast is temporarily unavailable.",
                ForecastSnapshot.DISCLAIMER
        );
    }
}
