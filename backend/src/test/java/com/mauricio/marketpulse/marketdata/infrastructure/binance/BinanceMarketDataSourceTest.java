package com.mauricio.marketpulse.marketdata.infrastructure.binance;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.application.MarketEventHandler;
import com.mauricio.marketpulse.observability.MarketMetrics;
import com.mauricio.marketpulse.observability.SystemStatusService;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class BinanceMarketDataSourceTest {

    @Test
    void schedulesOnlyOneReconnectForDuplicateTerminalCallbacksFromSameGeneration() {
        MarketPulseProperties properties = new MarketPulseProperties();
        properties.setSymbols(List.of("BTCUSDT"));
        properties.getBinance().setReconnectMaxDelay(Duration.ZERO);

        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        @SuppressWarnings("unchecked")
        ScheduledFuture<?> scheduledFuture = mock(ScheduledFuture.class);
        doReturn(scheduledFuture)
                .when(scheduler)
                .schedule(any(Runnable.class), anyLong(), eq(MILLISECONDS));

        MarketMetrics metrics = mock(MarketMetrics.class);
        SystemStatusService statusService = mock(SystemStatusService.class);
        BinanceMarketDataSource source = new BinanceMarketDataSource(
                properties,
                mock(BinanceMessageMapper.class),
                mock(MarketEventHandler.class),
                statusService,
                metrics,
                mock(HttpClient.class),
                scheduler
        );

        source.start();
        source.reconnect(1);
        source.reconnect(1);

        verify(scheduler, times(2)).schedule(any(Runnable.class), anyLong(), eq(MILLISECONDS));
        verify(metrics).reconnect();
        verify(statusService).reconnecting("BINANCE");

        source.stop();
    }
}
