package com.mauricio.marketpulse.observability;

import com.mauricio.marketpulse.marketdata.domain.MarketEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class MarketMetrics {

    private final MeterRegistry registry;
    private final Map<String, Counter> receivedCounters = new ConcurrentHashMap<>();
    private final Counter duplicateCounter;
    private final Counter processingErrorCounter;
    private final Counter redisFailureCounter;
    private final Counter persistenceFailureCounter;
    private final Counter reconnectCounter;
    private final Counter bootstrapCandleCounter;
    private final Timer processingTimer;
    private final AtomicInteger upstreamConnected = new AtomicInteger();

    public MarketMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.duplicateCounter = registry.counter("marketpulse.events.duplicates");
        this.processingErrorCounter = registry.counter("marketpulse.events.processing.errors");
        this.redisFailureCounter = registry.counter("marketpulse.redis.failures");
        this.persistenceFailureCounter = registry.counter("marketpulse.persistence.failures");
        this.reconnectCounter = registry.counter("marketpulse.upstream.reconnects");
        this.bootstrapCandleCounter = registry.counter("marketpulse.bootstrap.candles");
        this.processingTimer = registry.timer("marketpulse.events.processing");
        Gauge.builder("marketpulse.upstream.connected", upstreamConnected, AtomicInteger::get)
                .description("Whether the configured market-data source is connected")
                .register(registry);
    }

    public void recordReceived(MarketEvent event) {
        String key = event.provider() + ':' + event.symbol() + ':' + event.streamType();
        receivedCounters.computeIfAbsent(key, ignored -> Counter.builder("marketpulse.events.received")
                        .tag("provider", event.provider())
                        .tag("symbol", event.symbol())
                        .tag("stream", event.streamType())
                        .register(registry))
                .increment();
    }

    public Timer.Sample startProcessing() {
        return Timer.start(registry);
    }

    public void stopProcessing(Timer.Sample sample) {
        sample.stop(processingTimer);
    }

    public void recordSourceLag(MarketEvent event) {
        long millis = Math.max(0, Duration.between(event.sourceEventTime(), event.receivedAt()).toMillis());
        registry.summary("marketpulse.source.lag", "provider", event.provider(), "stream", event.streamType())
                .record(millis);
    }

    public void duplicate() {
        duplicateCounter.increment();
    }

    public void processingError() {
        processingErrorCounter.increment();
    }

    public void redisFailure() {
        redisFailureCounter.increment();
    }

    public void persistenceFailure() {
        persistenceFailureCounter.increment();
    }

    public void reconnect() {
        reconnectCounter.increment();
    }

    public void bootstrappedCandles(int count) {
        bootstrapCandleCounter.increment(count);
    }

    public void upstreamConnected(boolean connected) {
        upstreamConnected.set(connected ? 1 : 0);
    }
}
