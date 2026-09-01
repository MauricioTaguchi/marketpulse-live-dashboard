package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.observability.SystemStatusService;
import com.mauricio.marketpulse.persistence.HotStateStore;
import com.mauricio.marketpulse.realtime.RealtimePublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class LiveBroadcastScheduler {

    private final MarketPulseProperties properties;
    private final HotStateStore hotStateStore;
    private final KpiService kpiService;
    private final RealtimePublisher publisher;
    private final SystemStatusService statusService;

    public LiveBroadcastScheduler(
            MarketPulseProperties properties,
            HotStateStore hotStateStore,
            KpiService kpiService,
            RealtimePublisher publisher,
            SystemStatusService statusService
    ) {
        this.properties = properties;
        this.hotStateStore = hotStateStore;
        this.kpiService = kpiService;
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

    @Scheduled(fixedRate = 5_000)
    public void publishSystemStatus() {
        statusService.redisAvailable(hotStateStore.isRedisAvailable());
        publisher.publishSystem(statusService.snapshot());
    }
}
