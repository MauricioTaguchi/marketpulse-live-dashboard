package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.marketdata.domain.ForecastSnapshot;
import com.mauricio.marketpulse.marketdata.domain.ForecastStatus;
import com.mauricio.marketpulse.persistence.CandleRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ForecastServiceTest {

    private static final Instant NOW = Instant.parse("2026-09-01T18:00:00Z");

    @Test
    void disabledFeatureDoesNotReadTheRepositoryOrInventMarketValues() {
        CandleRepository repository = mock(CandleRepository.class);
        ForecastService service = service(repository, false);

        ForecastSnapshot result = service.current("binance", "btcusdt");

        assertEquals(ForecastStatus.DISABLED, result.status());
        assertEquals("BINANCE", result.provider());
        assertEquals("BTCUSDT", result.symbol());
        assertNull(result.asOf());
        assertNull(result.referencePrice());
        assertEquals(NOW, result.validUntil());
        assertFalse(service.isEnabled());
        verify(repository, never()).findLatest("BINANCE", "BTCUSDT", "1m", 500);
    }

    @Test
    void enabledFeatureReadsTheConfiguredDurableHistoryWindow() {
        CandleRepository repository = mock(CandleRepository.class);
        when(repository.findLatest("DEMO", "BTCUSDT", "1m", 500)).thenReturn(List.of());
        ForecastService service = service(repository, true);

        ForecastSnapshot result = service.current(" demo ", " btcusdt ");

        assertEquals(ForecastStatus.INSUFFICIENT_DATA, result.status());
        verify(repository).findLatest("DEMO", "BTCUSDT", "1m", 500);
    }

    @Test
    void repositoryFailureReturnsGenericUnavailableSnapshot() {
        CandleRepository repository = mock(CandleRepository.class);
        when(repository.findLatest("BINANCE", "BTCUSDT", "1m", 500))
                .thenThrow(new IllegalStateException("jdbc:postgresql://secret-host/private"));
        ForecastService service = service(repository, true);

        ForecastSnapshot result = service.current("BINANCE", "BTCUSDT");

        assertEquals(ForecastStatus.UNAVAILABLE, result.status());
        assertEquals(NOW, result.generatedAt());
        assertEquals(NOW, result.validUntil());
        assertNull(result.asOf());
        assertNull(result.referencePrice());
        assertTrue(result.forecasts().isEmpty());
        assertEquals("Forecast is temporarily unavailable.", result.statusMessage());
        assertFalse(result.statusMessage().contains("secret-host"));
    }

    private static ForecastService service(CandleRepository repository, boolean enabled) {
        return new ForecastService(
                new ForecastEngine(),
                repository,
                Clock.fixed(NOW, ZoneOffset.UTC),
                enabled,
                500,
                ForecastEngine.MINIMUM_HISTORY,
                Duration.ofMinutes(3)
        );
    }
}
