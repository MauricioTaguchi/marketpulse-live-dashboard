package com.mauricio.marketpulse.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.MarketSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;

@Repository
public class RedisHotStateStore implements HotStateStore {

    private static final Logger LOGGER = LoggerFactory.getLogger(RedisHotStateStore.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Duration snapshotTtl;
    private final Duration candleTtl;
    private final ConcurrentMap<String, MarketSnapshot> snapshotFallback = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, CandleEvent> candleFallback = new ConcurrentHashMap<>();
    private final String provider;
    private final AtomicBoolean redisAvailable = new AtomicBoolean(false);

    public RedisHotStateStore(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            MarketPulseProperties properties,
            Environment environment
    ) {
        // Select the namespace before any event arrives, including cold REST reads.
        this.provider = environment.matchesProfiles("demo") ? "DEMO" : "BINANCE";
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(properties, "properties");
        this.snapshotTtl = requirePositive(properties.getCache().getSnapshotTtl(), "snapshotTtl");
        this.candleTtl = requirePositive(properties.getCache().getCandleTtl(), "candleTtl");
    }

    @Override
    public void putSnapshot(MarketSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        String symbol = normalizeSymbol(snapshot.symbol());
        if (!provider.equalsIgnoreCase(snapshot.provider())) {
            throw new IllegalArgumentException("Snapshot provider does not match the active feed");
        }
        MarketSnapshot latest = snapshotFallback.compute(
                symbol,
                (ignored, current) -> newerSnapshot(current, snapshot)
        );

        writeJson(snapshotKey(provider, symbol), latest, snapshotTtl);
    }

    @Override
    public Optional<MarketSnapshot> getSnapshot(String symbol) {
        String normalizedSymbol = normalizeSymbol(symbol);
        MarketSnapshot local = snapshotFallback.get(normalizedSymbol);
        if (local != null && isFresh(local.updatedAt(), snapshotTtl)) {
            return Optional.of(local);
        }
        if (local != null) {
            snapshotFallback.remove(normalizedSymbol, local);
        }
        readJson(snapshotKey(provider, normalizedSymbol), MarketSnapshot.class)
                .filter(snapshot -> provider.equals(snapshot.provider()) && normalizedSymbol.equals(snapshot.symbol()))
                .ifPresent(snapshot -> snapshotFallback.merge(normalizedSymbol, snapshot, RedisHotStateStore::newerSnapshot));
        return Optional.ofNullable(snapshotFallback.get(normalizedSymbol));
    }

    @Override
    public void putCurrentCandle(CandleEvent candle) {
        Objects.requireNonNull(candle, "candle");
        String symbol = normalizeSymbol(candle.symbol());
        String interval = normalizeInterval(candle.interval());
        if (!provider.equalsIgnoreCase(candle.provider())) {
            throw new IllegalArgumentException("Candle provider does not match the active feed");
        }
        String fallbackKey = candleFallbackKey(symbol, interval);
        CandleEvent latest = candleFallback.compute(
                fallbackKey,
                (ignored, current) -> newerCandle(current, candle)
        );

        writeJson(candleKey(provider, symbol, interval), latest, candleTtl);
    }

    @Override
    public Optional<CandleEvent> getCurrentCandle(String symbol, String interval) {
        String normalizedSymbol = normalizeSymbol(symbol);
        String normalizedInterval = normalizeInterval(interval);
        String fallbackKey = candleFallbackKey(normalizedSymbol, normalizedInterval);
        CandleEvent local = candleFallback.get(fallbackKey);
        if (local != null && isFresh(local.receivedAt(), candleTtl)) {
            return Optional.of(local);
        }
        if (local != null) {
            candleFallback.remove(fallbackKey, local);
        }
        readJson(candleKey(provider, normalizedSymbol, normalizedInterval), CandleEvent.class)
                .filter(candle -> provider.equals(candle.provider()) && normalizedSymbol.equals(candle.symbol())
                        && normalizedInterval.equals(candle.interval()))
                .ifPresent(candle -> candleFallback.merge(fallbackKey, candle, RedisHotStateStore::newerCandle));
        return Optional.ofNullable(candleFallback.get(fallbackKey));
    }

    @Override
    public boolean isRedisAvailable() {
        return redisAvailable.get();
    }

    private void writeJson(String key, Object value, Duration ttl) {
        final String json;
        try {
            json = objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            LOGGER.warn("Could not serialize hot state for key {}", key, exception);
            return;
        }

        try {
            redisTemplate.opsForValue().set(key, json, ttl);
            redisAvailable.set(true);
        } catch (RuntimeException exception) {
            redisAvailable.set(false);
            LOGGER.warn("Redis write failed for key {}; using in-memory fallback", key, exception);
        }
    }

    private <T> Optional<T> readJson(String key, Class<T> type) {
        final String json;
        try {
            json = redisTemplate.opsForValue().get(key);
            redisAvailable.set(true);
        } catch (RuntimeException exception) {
            redisAvailable.set(false);
            LOGGER.warn("Redis read failed for key {}; using in-memory fallback", key, exception);
            return Optional.empty();
        }

        if (json == null) {
            return Optional.empty();
        }

        try {
            return Optional.of(objectMapper.readValue(json, type));
        } catch (JsonProcessingException exception) {
            LOGGER.warn("Could not deserialize hot state for key {}; using in-memory fallback", key, exception);
            return Optional.empty();
        }
    }

    private static MarketSnapshot newerSnapshot(MarketSnapshot first, MarketSnapshot second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        if (second.version() != first.version()) {
            return second.version() > first.version() ? second : first;
        }
        return second.sourceEventTime().isAfter(first.sourceEventTime()) ? second : first;
    }

    private static CandleEvent newerCandle(CandleEvent first, CandleEvent second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        int openTimeComparison = second.openTime().compareTo(first.openTime());
        if (openTimeComparison != 0) {
            return openTimeComparison > 0 ? second : first;
        }
        if (first.closed() != second.closed()) {
            return second.closed() ? second : first;
        }
        return second.sourceEventTime().isAfter(first.sourceEventTime()) ? second : first;
    }

    private static String snapshotKey(String provider, String symbol) {
        return "md:{" + provider + ':' + symbol + "}:snapshot";
    }

    private static String candleKey(String provider, String symbol, String interval) {
        return "md:{" + provider + ':' + symbol + "}:candle:" + interval + ":current";
    }

    private static String candleFallbackKey(String symbol, String interval) {
        return symbol + ':' + interval;
    }

    private static String normalizeSymbol(String symbol) {
        Objects.requireNonNull(symbol, "symbol");
        return symbol.toUpperCase(Locale.ROOT);
    }

    private static String normalizeInterval(String interval) {
        Objects.requireNonNull(interval, "interval");
        return interval.toLowerCase(Locale.ROOT);
    }

    private static Duration requirePositive(Duration duration, String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return duration;
    }

    private static boolean isFresh(Instant writtenAt, Duration ttl) {
        return writtenAt != null && writtenAt.plus(ttl).isAfter(Instant.now());
    }
}
