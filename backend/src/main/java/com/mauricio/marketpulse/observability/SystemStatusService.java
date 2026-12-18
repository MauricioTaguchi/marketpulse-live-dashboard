package com.mauricio.marketpulse.observability;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.MarketEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class SystemStatusService {

    private static final int RATE_WINDOW_SECONDS = 10;
    private static final Duration LATENCY_WINDOW = Duration.ofMinutes(5);
    private static final Duration RECONNECT_WINDOW = Duration.ofHours(24);
    private static final int MAX_RECONNECT_EVENTS = 10_000;
    private static final int CANDLE_WINDOW_MINUTES = 60;

    private final Clock clock;
    private final Instant startedAt;
    private final AtomicReference<String> provider = new AtomicReference<>("UNINITIALIZED");
    private final AtomicReference<ProviderConnectionState> state =
            new AtomicReference<>(ProviderConnectionState.STARTING);
    private final AtomicBoolean connected = new AtomicBoolean();
    private final AtomicBoolean redisAvailable = new AtomicBoolean(false);
    private final AtomicReference<Instant> lastEventAt = new AtomicReference<>();
    private final Map<String, StreamWindow> streams = new ConcurrentHashMap<>();
    private final Map<String, CandleCoverageWindow> candleCoverage;
    private final BoundedLatencyWindow latencies = new BoundedLatencyWindow();
    private final BoundedTimestampWindow reconnects = new BoundedTimestampWindow(
            RECONNECT_WINDOW,
            MAX_RECONNECT_EVENTS
    );

    @Autowired
    public SystemStatusService(MarketPulseProperties properties) {
        this(Clock.systemUTC(), properties.getSymbols());
    }

    SystemStatusService(Clock clock, List<String> symbols) {
        this.clock = clock;
        this.startedAt = clock.instant();
        Map<String, CandleCoverageWindow> windows = new HashMap<>();
        symbols.forEach(symbol -> windows.put(symbol, new CandleCoverageWindow()));
        this.candleCoverage = Map.copyOf(windows);
    }

    public void bootstrapping(String providerName) {
        provider.set(providerName);
        state.set(ProviderConnectionState.BOOTSTRAPPING);
    }

    public void connected(String providerName, boolean demo) {
        provider.set(providerName);
        connected.set(true);
        state.set(demo ? ProviderConnectionState.DEMO : ProviderConnectionState.LIVE);
    }

    public void reconnecting(String providerName) {
        provider.set(providerName);
        boolean wasConnected = connected.getAndSet(false);
        ProviderConnectionState previous = state.getAndSet(ProviderConnectionState.RECONNECTING);
        if (previous != ProviderConnectionState.RECONNECTING
                && (wasConnected
                || previous == ProviderConnectionState.LIVE
                || previous == ProviderConnectionState.DEMO
                || previous == ProviderConnectionState.DEGRADED)) {
            reconnects.record(clock.instant());
        }
    }

    public void degraded() {
        state.set(ProviderConnectionState.DEGRADED);
    }

    public void persistenceHealthy() {
        if (connected.get() && state.get() == ProviderConnectionState.DEGRADED) {
            state.compareAndSet(
                    ProviderConnectionState.DEGRADED,
                    "DEMO".equalsIgnoreCase(provider.get())
                            ? ProviderConnectionState.DEMO
                            : ProviderConnectionState.LIVE
            );
        }
    }

    public void offline() {
        connected.set(false);
        state.set(ProviderConnectionState.OFFLINE);
    }

    public void eventReceived(MarketEvent event) {
        Instant now = clock.instant();
        lastEventAt.set(now);
        String streamKey = event.symbol() + ':' + event.streamType();
        streams.computeIfAbsent(streamKey, ignored -> new StreamWindow(event.streamType()))
                .record(now, event.sourceEventTime());
        latencies.record(
                now,
                Math.max(0, Duration.between(event.sourceEventTime(), event.receivedAt()).toMillis())
        );

        if (event instanceof CandleEvent candle) {
            candleObserved(candle);
        }
    }

    /** Adds a historical or live closed candle to coverage without inflating event throughput. */
    public void candleObserved(CandleEvent candle) {
        if (candle.closed() && "1m".equals(candle.interval())) {
            CandleCoverageWindow window = candleCoverage.get(candle.symbol());
            if (window != null) {
                window.record(candle.openTime());
            }
        }
    }

    public void redisAvailable(boolean available) {
        redisAvailable.set(available);
    }

    public SystemStatusSnapshot snapshot() {
        Instant checkedAt = clock.instant();
        boolean sourceConnected = connected.get();
        Map<String, StreamStatusSnapshot> streamSnapshots = new HashMap<>();
        double throughput = 0;
        for (Map.Entry<String, StreamWindow> entry : streams.entrySet()) {
            StreamStatusSnapshot stream = entry.getValue().snapshot(checkedAt, sourceConnected);
            streamSnapshots.put(entry.getKey(), stream);
            throughput += stream.eventsPerSecond();
        }

        return new SystemStatusSnapshot(
                1,
                provider.get(),
                state.get(),
                sourceConnected,
                redisAvailable.get(),
                lastEventAt.get(),
                startedAt,
                checkedAt,
                round(throughput, 2),
                latencies.percentile95(checkedAt),
                reconnects.count(checkedAt),
                candleCoveragePercent(checkedAt),
                Map.copyOf(streamSnapshots)
        );
    }

    private double candleCoveragePercent(Instant checkedAt) {
        // Count each configured pair even when its entire window is empty.
        long expected = (long) candleCoverage.size() * CANDLE_WINDOW_MINUTES;
        if (expected == 0) {
            return 0;
        }
        long observed = candleCoverage.values().stream()
                .mapToLong(window -> window.observedMinutesAt(checkedAt))
                .sum();
        return round(100.0d * observed / expected, 2);
    }

    private static double round(double value, int scale) {
        double factor = Math.pow(10, scale);
        return Math.round(value * factor) / factor;
    }

    private static final class StreamWindow {
        private final double staleAfterSeconds;
        private final long[] bucketSeconds = new long[RATE_WINDOW_SECONDS];
        private final long[] bucketCounts = new long[RATE_WINDOW_SECONDS];
        private long receivedEvents;
        private long firstSeenSecond = Long.MAX_VALUE;
        private Instant lastSourceEventAt;

        private StreamWindow(String streamType) {
            this.staleAfterSeconds = streamType.equals("ticker") || streamType.startsWith("kline_")
                    ? 3
                    : Double.POSITIVE_INFINITY;
        }

        private synchronized void record(Instant receivedAt, Instant sourceEventAt) {
            long second = receivedAt.getEpochSecond();
            int bucket = Math.floorMod(second, RATE_WINDOW_SECONDS);
            if (bucketSeconds[bucket] != second) {
                bucketSeconds[bucket] = second;
                bucketCounts[bucket] = 0;
            }
            bucketCounts[bucket]++;
            receivedEvents++;
            firstSeenSecond = Math.min(firstSeenSecond, second);
            if (lastSourceEventAt == null || sourceEventAt.isAfter(lastSourceEventAt)) {
                lastSourceEventAt = sourceEventAt;
            }
        }

        private synchronized StreamStatusSnapshot snapshot(Instant checkedAt, boolean sourceConnected) {
            long checkedSecond = checkedAt.getEpochSecond();
            long lowerBound = checkedSecond - RATE_WINDOW_SECONDS + 1L;
            long recentEvents = 0;
            for (int index = 0; index < RATE_WINDOW_SECONDS; index++) {
                if (bucketSeconds[index] >= lowerBound && bucketSeconds[index] <= checkedSecond) {
                    recentEvents += bucketCounts[index];
                }
            }
            long activeSeconds = firstSeenSecond == Long.MAX_VALUE
                    ? RATE_WINDOW_SECONDS
                    : Math.max(1, Math.min(RATE_WINDOW_SECONDS, checkedSecond - firstSeenSecond + 1));
            double rate = round((double) recentEvents / activeSeconds, 2);
            double freshness = lastSourceEventAt == null
                    ? 0
                    : Math.max(0, Duration.between(lastSourceEventAt, checkedAt).toMillis() / 1_000.0d);
            String streamState;
            if (!sourceConnected) {
                streamState = "DOWN";
            } else if (freshness > staleAfterSeconds) {
                streamState = "STALE";
            } else {
                streamState = "HEALTHY";
            }
            return new StreamStatusSnapshot(
                    streamState,
                    lastSourceEventAt,
                    round(freshness, 3),
                    receivedEvents,
                    rate
            );
        }

    }

    private static final class BoundedLatencyWindow {
        private final TreeMap<Long, Map<Long, Long>> countsBySecond = new TreeMap<>();

        private synchronized void record(Instant observedAt, long latencyMs) {
            long second = observedAt.getEpochSecond();
            countsBySecond.computeIfAbsent(second, ignored -> new HashMap<>())
                    .merge(bucket(latencyMs), 1L, Long::sum);
            expireBefore(countsBySecond.lastKey());
        }

        private synchronized double percentile95(Instant checkedAt) {
            long second = checkedAt.getEpochSecond();
            expireBefore(second);
            TreeMap<Long, Long> totals = new TreeMap<>();
            long count = 0;
            for (Map<Long, Long> histogram : countsBySecond.headMap(second, true).values()) {
                for (var bin : histogram.entrySet()) {
                    totals.merge(bin.getKey(), bin.getValue(), Long::sum);
                    count += bin.getValue();
                }
            }
            long rank = count - count / 20; // ceil(0.95 * count)
            for (var bin : totals.entrySet()) {
                rank -= bin.getValue();
                if (rank <= 0) {
                    return bin.getKey();
                }
            }
            return 0;
        }

        private void expireBefore(long second) {
            countsBySecond.headMap(second - LATENCY_WINDOW.toSeconds(), true).clear();
        }

        private static long bucket(long millis) {
            // Keep millisecond precision up to 4095 ms. Beyond that, retain 128
            // bins per power of two to bound memory even with extreme clock skew.
            if (millis < 4096) {
                return millis;
            }
            long width = Long.highestOneBit(millis) / 128;
            return millis - millis % width;
        }
    }

    private static final class BoundedTimestampWindow {
        private final Duration duration;
        private final int capacity;
        private final ArrayDeque<Instant> timestamps = new ArrayDeque<>();

        private BoundedTimestampWindow(Duration duration, int capacity) {
            this.duration = duration;
            this.capacity = capacity;
        }

        private synchronized void record(Instant timestamp) {
            timestamps.addLast(timestamp);
            prune(timestamp);
            while (timestamps.size() > capacity) {
                timestamps.removeFirst();
            }
        }

        private synchronized long count(Instant checkedAt) {
            prune(checkedAt);
            return timestamps.size();
        }

        private void prune(Instant checkedAt) {
            Instant cutoff = checkedAt.minus(duration);
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.removeFirst();
            }
        }
    }

    private static final class CandleCoverageWindow {
        private final Set<Long> observedMinutes = new HashSet<>();

        private synchronized void record(Instant candleOpenTime) {
            long minute = candleOpenTime.truncatedTo(ChronoUnit.MINUTES).getEpochSecond() / 60;
            observedMinutes.add(minute);
            if (observedMinutes.size() > CANDLE_WINDOW_MINUTES * 2) {
                long newest = observedMinutes.stream().mapToLong(Long::longValue).max().orElse(minute);
                observedMinutes.removeIf(value -> value < newest - CANDLE_WINDOW_MINUTES + 1L);
            }
        }

        private synchronized long observedMinutesAt(Instant checkedAt) {
            long currentMinute = checkedAt.truncatedTo(ChronoUnit.MINUTES).getEpochSecond() / 60;
            long latestExpectedMinute = currentMinute - 1;
            long earliestWindowMinute = latestExpectedMinute - CANDLE_WINDOW_MINUTES + 1L;
            observedMinutes.removeIf(value -> value < earliestWindowMinute);
            return observedMinutes.stream()
                    .filter(value -> value >= earliestWindowMinute && value <= latestExpectedMinute)
                    .count();
        }
    }

}
