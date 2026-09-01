package com.mauricio.marketpulse.marketdata.infrastructure.binance;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.application.KpiService;
import com.mauricio.marketpulse.observability.MarketMetrics;
import com.mauricio.marketpulse.observability.SystemStatusService;
import com.mauricio.marketpulse.persistence.CandleRepository;
import com.mauricio.marketpulse.realtime.RealtimePublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@Profile("!demo")
public class MarketHistoryBootstrap {

    private static final Logger log = LoggerFactory.getLogger(MarketHistoryBootstrap.class);

    private final BinanceRestClient restClient;
    private final CandleRepository candleRepository;
    private final MarketPulseProperties properties;
    private final MarketMetrics metrics;
    private final KpiService kpiService;
    private final SystemStatusService statusService;
    private final RealtimePublisher realtimePublisher;

    public MarketHistoryBootstrap(
            BinanceRestClient restClient,
            CandleRepository candleRepository,
            MarketPulseProperties properties,
            MarketMetrics metrics,
            KpiService kpiService,
            SystemStatusService statusService,
            RealtimePublisher realtimePublisher
    ) {
        this.restClient = restClient;
        this.candleRepository = candleRepository;
        this.properties = properties;
        this.metrics = metrics;
        this.kpiService = kpiService;
        this.statusService = statusService;
        this.realtimePublisher = realtimePublisher;
    }

    public void bootstrap() {
        boolean failed = false;
        for (String symbol : properties.getSymbols()) {
            try {
                synchronizeRecentCandles(symbol, "Bootstrapped", false);
            } catch (RuntimeException exception) {
                failed = true;
                metrics.persistenceFailure();
                statusService.degraded();
                log.warn("Historical bootstrap failed for {}: {}", symbol, exception.getMessage());
            }
        }
        if (!failed) {
            statusService.persistenceHealthy();
        }
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
    public void reconcileRecentCandles() {
        boolean failed = false;
        for (String symbol : properties.getSymbols()) {
            try {
                synchronizeRecentCandles(symbol, "Reconciled", true);
            } catch (RuntimeException exception) {
                failed = true;
                metrics.persistenceFailure();
                statusService.degraded();
                log.warn("Recent candle reconciliation failed for {}: {}", symbol, exception.getMessage());
            }
        }
        if (!failed) {
            statusService.persistenceHealthy();
        }
    }

    private void synchronizeRecentCandles(String symbol, String operation, boolean publishMissing) {
        List<CandleEvent> closedCandles = restClient
                .fetchLatestCandles(symbol, "1m", properties.getBootstrapLimit())
                .stream()
                .filter(CandleEvent::closed)
                .toList();
        Set<java.time.Instant> persistedOpenTimes = publishMissing
                ? candleRepository.findLatest(
                        "BINANCE",
                        symbol,
                        "1m",
                        properties.getBootstrapLimit()
                ).stream().map(CandleEvent::openTime).collect(Collectors.toUnmodifiableSet())
                : Set.of();

        int affected = candleRepository.upsertClosedCandles(closedCandles);
        if (!closedCandles.isEmpty()) {
            candleRepository.upsertClosedAndCheckpoint(closedCandles.get(closedCandles.size() - 1));
        }
        closedCandles.forEach(kpiService::onCandle);
        closedCandles.forEach(statusService::candleObserved);
        if (publishMissing) {
            closedCandles.stream()
                    .filter(candle -> !persistedOpenTimes.contains(candle.openTime()))
                    .forEach(realtimePublisher::publishCandle);
        }
        metrics.bootstrappedCandles(affected);
        log.info("{} {} closed 1m candles for {}", operation, affected, symbol);
    }
}
