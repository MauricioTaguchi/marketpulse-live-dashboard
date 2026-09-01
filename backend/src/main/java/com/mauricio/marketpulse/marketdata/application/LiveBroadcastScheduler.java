package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.observability.SystemStatusService;
import com.mauricio.marketpulse.persistence.HotStateStore;
import com.mauricio.marketpulse.realtime.RealtimePublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class LiveBroadcastScheduler {

    private static final Logger log = LoggerFactory.getLogger(LiveBroadcastScheduler.class);

    private final MarketPulseProperties properties;
    private final HotStateStore hotStateStore;
    private final KpiService kpiService;
    private final ForecastService forecastService;
    private final MarketDataSource dataSource;
    private final RealtimePublisher publisher;
    private final SystemStatusService statusService;

    public LiveBroadcastScheduler(
            MarketPulseProperties properties,
            HotStateStore hotStateStore,
            KpiService kpiService,
            ForecastService forecastService,
            MarketDataSource dataSource,
            RealtimePublisher publisher,
            SystemStatusService statusService
    ) {
        this.properties = properties;
        this.hotStateStore = hotStateStore;
        this.kpiService = kpiService;
        this.forecastService = forecastService;
        this.dataSource = dataSource;
        this.publisher = publisher;
        this.statusService = statusService;
    }

    @Scheduled(fixedRate = 1_000)
    public void publishKpis() {
        for (String symbol : properties.getSymbols()) {
            hotStateStore.getSnapshot(symbol).ifPresent(snapshot ->
                    kpiService.current(snapshot.provider(), symbol).ifPresent(publisher::publishKpi));
        }
    }

    @Scheduled(
            initialDelayString = "${marketpulse.forecast.refresh-interval:15s}",
            fixedDelayString = "${marketpulse.forecast.refresh-interval:15s}"
    )
    public void publishForecasts() {
        for (String symbol : properties.getSymbols()) {
            try {
                publisher.publishForecast(forecastService.current(dataSource.name(), symbol));
            } catch (RuntimeException exception) {
                log.warn("Forecast publication failed for {}; continuing with other markets",
                        symbol, exception);
            }
        }
    }

    @Scheduled(fixedRate = 5_000)
    public void publishSystemStatus() {
        statusService.redisAvailable(hotStateStore.isRedisAvailable());
        publisher.publishSystem(statusService.snapshot());
    }
}
