package com.mauricio.marketpulse.api;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.application.KpiService;
import com.mauricio.marketpulse.marketdata.application.ForecastService;
import com.mauricio.marketpulse.marketdata.application.MarketDataSource;
import com.mauricio.marketpulse.persistence.CandleRepository;
import com.mauricio.marketpulse.persistence.HotStateStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MarketControllerTest {

    @Mock
    private MarketDataSource dataSource;
    @Mock
    private HotStateStore hotStateStore;
    @Mock
    private CandleRepository candleRepository;
    @Mock
    private KpiService kpiService;
    @Mock
    private ForecastService forecastService;

    private MarketController controller;

    @BeforeEach
    void setUp() {
        MarketPulseProperties properties = new MarketPulseProperties();
        properties.setSymbols(List.of("BTCUSDT"));
        when(dataSource.name()).thenReturn("DEMO");
        controller = new MarketController(
                properties,
                dataSource,
                hotStateStore,
                candleRepository,
                kpiService,
                forecastService
        );
    }

    @Test
    void readsHistoryOnlyFromTheActiveProvider() {
        when(candleRepository.findLatest("DEMO", "BTCUSDT", "1m", 25))
                .thenReturn(List.of());
        when(hotStateStore.getCurrentCandle("BTCUSDT", "1m"))
                .thenReturn(Optional.empty());

        controller.candles("btcusdt", "1m", 25);

        verify(candleRepository).findLatest("DEMO", "BTCUSDT", "1m", 25);
    }

    @Test
    void computesForecastOnlyForTheActiveProvider() {
        controller.forecast("btcusdt");

        verify(forecastService).current("DEMO", "BTCUSDT");
    }
}
