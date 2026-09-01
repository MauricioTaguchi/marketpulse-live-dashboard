package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.marketdata.infrastructure.binance.MarketHistoryBootstrap;
import com.mauricio.marketpulse.observability.SystemStatusService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class MarketDataCoordinator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MarketDataCoordinator.class);

    private final MarketDataSource dataSource;
    private final ObjectProvider<MarketHistoryBootstrap> bootstrapProvider;
    private final SystemStatusService statusService;

    public MarketDataCoordinator(
            MarketDataSource dataSource,
            ObjectProvider<MarketHistoryBootstrap> bootstrapProvider,
            SystemStatusService statusService
    ) {
        this.dataSource = dataSource;
        this.bootstrapProvider = bootstrapProvider;
        this.statusService = statusService;
    }

    @Override
    public void run(ApplicationArguments args) {
        MarketHistoryBootstrap bootstrap = bootstrapProvider.getIfAvailable();
        if (bootstrap != null) {
            statusService.bootstrapping(dataSource.name());
            try {
                bootstrap.bootstrap();
            } catch (RuntimeException exception) {
                log.warn("Starting live stream despite bootstrap failure", exception);
            }
        }
        dataSource.start();
    }

    @PreDestroy
    public void stop() {
        dataSource.stop();
    }
}
