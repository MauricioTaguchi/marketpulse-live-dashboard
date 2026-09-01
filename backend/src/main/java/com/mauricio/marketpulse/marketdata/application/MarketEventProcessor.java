package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.DataStatus;
import com.mauricio.marketpulse.marketdata.domain.MarketEvent;
import com.mauricio.marketpulse.marketdata.domain.MarketSnapshot;
import com.mauricio.marketpulse.marketdata.domain.TickerEvent;
import com.mauricio.marketpulse.marketdata.domain.TradeEvent;
import com.mauricio.marketpulse.observability.MarketMetrics;
import com.mauricio.marketpulse.observability.SystemStatusService;
import com.mauricio.marketpulse.persistence.CandleRepository;
import com.mauricio.marketpulse.persistence.HotStateStore;
import com.mauricio.marketpulse.realtime.RealtimePublisher;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

@Component
public class MarketEventProcessor implements MarketEventHandler {

    private static final Logger log = LoggerFactory.getLogger(MarketEventProcessor.class);

    private final EventOrderGuard orderGuard;
    private final CandleRepository candleRepository;
    private final HotStateStore hotStateStore;
    private final KpiService kpiService;
    private final RealtimePublisher realtimePublisher;
    private final SystemStatusService statusService;
    private final MarketMetrics metrics;
    private final Set<String> allowedSymbols;
    private final Map<String, AtomicLong> snapshotVersions = new ConcurrentHashMap<>();

    public MarketEventProcessor(
            EventOrderGuard orderGuard,
            CandleRepository candleRepository,
            HotStateStore hotStateStore,
            KpiService kpiService,
            RealtimePublisher realtimePublisher,
            SystemStatusService statusService,
            MarketMetrics metrics,
            MarketPulseProperties properties
    ) {
        this.orderGuard = orderGuard;
        this.candleRepository = candleRepository;
        this.hotStateStore = hotStateStore;
        this.kpiService = kpiService;
        this.realtimePublisher = realtimePublisher;
        this.statusService = statusService;
        this.metrics = metrics;
        this.allowedSymbols = properties.getSymbols().stream()
                .map(String::toUpperCase)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public void handle(MarketEvent event) {
        if (!allowedSymbols.contains(event.symbol().toUpperCase())) {
            return;
        }

        Timer.Sample sample = metrics.startProcessing();
        try {
            metrics.recordReceived(event);
            metrics.recordSourceLag(event);
            statusService.eventReceived(event);

            // Persistence is idempotent and must happen before the in-memory cursor advances.
            // This lets an exact or older retry repair durable history without re-publishing it.
            if (event instanceof CandleEvent candle && candle.closed()) {
                cacheCandle(candle);
                persistClosedCandle(candle);
            }

            if (!orderGuard.accept(event)) {
                metrics.duplicate();
                return;
            }

            if (event instanceof TradeEvent trade) {
                processTrade(trade);
            } else if (event instanceof TickerEvent ticker) {
                processTicker(ticker);
            } else if (event instanceof CandleEvent candle) {
                processCandle(candle);
            }
        } catch (RuntimeException exception) {
            metrics.processingError();
            log.warn("Market event processing failed for {} {}: {}",
                    event.symbol(), event.streamType(), exception.getMessage());
        } finally {
            metrics.stopProcessing(sample);
        }
    }

    private void processTrade(TradeEvent trade) {
        kpiService.onTrade(trade);
        realtimePublisher.queueTrade(trade);
    }

    private void processTicker(TickerEvent ticker) {
        long version = nextSnapshotVersion(ticker.symbol());
        MarketSnapshot snapshot = new MarketSnapshot(
                MarketEvent.SCHEMA_VERSION,
                ticker.provider(),
                ticker.symbol(),
                version,
                ticker.lastPrice(),
                ticker.bidPrice(),
                ticker.askPrice(),
                ticker.openPrice24h(),
                ticker.priceChange(),
                ticker.priceChangePercent(),
                ticker.highPrice24h(),
                ticker.lowPrice24h(),
                ticker.baseVolume24h(),
                ticker.quoteVolume24h(),
                ticker.sourceEventTime(),
                Instant.now(),
                DataStatus.LIVE
        );
        hotStateStore.putSnapshot(snapshot);
        statusService.redisAvailable(hotStateStore.isRedisAvailable());
        kpiService.onSnapshot(snapshot);
        realtimePublisher.publishSnapshot(snapshot);
    }

    private void processCandle(CandleEvent candle) {
        if (!candle.closed()) {
            cacheCandle(candle);
        }
        if (candle.closed()) {
            kpiService.onCandle(candle);
        }
        realtimePublisher.publishCandle(candle);
    }

    private void cacheCandle(CandleEvent candle) {
        hotStateStore.putCurrentCandle(candle);
        statusService.redisAvailable(hotStateStore.isRedisAvailable());
    }

    private void persistClosedCandle(CandleEvent candle) {
        try {
            candleRepository.upsertClosedAndCheckpoint(candle);
            statusService.persistenceHealthy();
        } catch (RuntimeException exception) {
            metrics.persistenceFailure();
            statusService.degraded();
            throw exception;
        }
    }

    private long nextSnapshotVersion(String symbol) {
        return snapshotVersions.computeIfAbsent(symbol, key -> {
            long persistedVersion = hotStateStore.getSnapshot(key)
                    .map(MarketSnapshot::version)
                    .orElse(0L);
            return new AtomicLong(persistedVersion);
        }).incrementAndGet();
    }
}
