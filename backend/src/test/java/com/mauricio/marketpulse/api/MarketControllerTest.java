package com.mauricio.marketpulse.api;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void cachedUpdateCannotReopenAConfirmedCandleOrCrossMarketBoundaries() {
        Instant time = Instant.parse("2026-11-01T12:00:00Z");
        CandleEvent confirmed = candle("DEMO", "BTCUSDT", time, 110, true);
        CandleEvent next = candle("DEMO", "BTCUSDT", time.plusSeconds(60), 112, false);
        when(candleRepository.findLatest("DEMO", "BTCUSDT", "1m", 25)).thenReturn(List.of(confirmed));
        for (CandleEvent cached : List.of(
                candle("DEMO", "BTCUSDT", time, 100, false),
                candle("DEMO", "BTCUSDT", time, 101, true),
                candle("BINANCE", "BTCUSDT", next.openTime(), 115, false),
                candle("DEMO", "ETHUSDT", next.openTime(), 116, false))) {
            when(hotStateStore.getCurrentCandle("BTCUSDT", "1m")).thenReturn(Optional.of(cached));
            assertEquals(List.of(CandleResponse.from(confirmed)), controller.candles("btcusdt", "1m", 25));
        }
        when(hotStateStore.getCurrentCandle("BTCUSDT", "1m")).thenReturn(Optional.of(next));
        assertEquals(List.of(CandleResponse.from(confirmed), CandleResponse.from(next)),
                controller.candles("btcusdt", "1m", 25));
    }

    private static CandleEvent candle(String provider, String symbol, Instant time, int price, boolean closed) {
        BigDecimal value = BigDecimal.valueOf(price);
        return new CandleEvent(provider, symbol, "1m", time, time.plusMillis(59_999), value, value, value, value,
                BigDecimal.ONE, value, null, 1, 1, closed, time, time);
    }

    @Test
    void computesForecastOnlyForTheActiveProvider() {
        controller.forecast("btcusdt");

        verify(forecastService).current("DEMO", "BTCUSDT");
    }
}
