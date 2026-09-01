package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.ForecastDataQuality;
import com.mauricio.marketpulse.marketdata.domain.ForecastSnapshot;
import com.mauricio.marketpulse.marketdata.domain.ForecastStatus;
import com.mauricio.marketpulse.persistence.CandleRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Loads the durable candle window and delegates all calculations to the pure engine. */
@Service
public final class ForecastService {

    private static final Logger log = LoggerFactory.getLogger(ForecastService.class);

    private final ForecastEngine engine;
    private final CandleRepository candleRepository;
    private final Clock clock;
    private final boolean enabled;
    private final int historyLimit;
    private final int minimumHistory;
    private final Duration maxDataAge;

    @Autowired
    public ForecastService(
            ForecastEngine engine,
            CandleRepository candleRepository,
            MarketPulseProperties properties
    ) {
        this(
                engine,
                candleRepository,
                Clock.systemUTC(),
                properties.getForecast().isEnabled(),
                properties.getForecast().getHistoryLimit(),
                properties.getForecast().getMinimumHistory(),
                properties.getForecast().getMaxDataAge()
        );
    }

    public ForecastService(
            ForecastEngine engine,
            CandleRepository candleRepository,
            Clock clock,
            boolean enabled,
            int historyLimit,
            int minimumHistory,
            Duration maxDataAge
    ) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.candleRepository = Objects.requireNonNull(candleRepository, "candleRepository");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.maxDataAge = Objects.requireNonNull(maxDataAge, "maxDataAge");
        if (historyLimit < 1 || historyLimit > 1_000) {
            throw new IllegalArgumentException("historyLimit must be between 1 and 1000");
        }
        if (minimumHistory < ForecastEngine.MINIMUM_HISTORY) {
            throw new IllegalArgumentException(
                    "minimumHistory must be at least " + ForecastEngine.MINIMUM_HISTORY);
        }
        if (historyLimit < minimumHistory) {
            throw new IllegalArgumentException("historyLimit must be at least minimumHistory");
        }
        if (maxDataAge.isNegative() || maxDataAge.isZero()) {
            throw new IllegalArgumentException("maxDataAge must be positive");
        }
        this.enabled = enabled;
        this.historyLimit = historyLimit;
        this.minimumHistory = minimumHistory;
    }

    public ForecastSnapshot current(String provider, String symbol) {
        String normalizedProvider = requireIdentity(provider, "provider");
        String normalizedSymbol = requireIdentity(symbol, "symbol");
        Instant generatedAt = clock.instant();
        if (!enabled) {
            return new ForecastSnapshot(
                    ForecastSnapshot.SCHEMA_VERSION,
                    normalizedProvider,
                    normalizedSymbol,
                    ForecastSnapshot.INTERVAL,
                    null,
                    null,
                    ForecastStatus.DISABLED,
                    List.of(),
                    new ForecastDataQuality(0, 0, java.math.BigDecimal.ZERO, 0),
                    generatedAt,
                    generatedAt,
                    "Forecasting is disabled by configuration.",
                    ForecastSnapshot.DISCLAIMER
            );
        }

        try {
            List<CandleEvent> candles = candleRepository.findLatest(
                    normalizedProvider,
                    normalizedSymbol,
                    ForecastSnapshot.INTERVAL,
                    historyLimit
            );
            return engine.forecast(
                    normalizedProvider,
                    normalizedSymbol,
                    candles,
                    generatedAt,
                    minimumHistory,
                    maxDataAge
            );
        } catch (RuntimeException exception) {
            log.warn("Forecast calculation is unavailable for {} {}", normalizedProvider,
                    normalizedSymbol, exception);
            return unavailable(normalizedProvider, normalizedSymbol, generatedAt);
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    private static ForecastSnapshot unavailable(
            String provider,
            String symbol,
            Instant generatedAt
    ) {
        return new ForecastSnapshot(
                ForecastSnapshot.SCHEMA_VERSION,
                provider,
                symbol,
                ForecastSnapshot.INTERVAL,
                null,
                null,
                ForecastStatus.UNAVAILABLE,
                List.of(),
                new ForecastDataQuality(0, 0, java.math.BigDecimal.ZERO, 0),
                generatedAt,
                generatedAt,
                "Forecast is temporarily unavailable.",
                ForecastSnapshot.DISCLAIMER
        );
    }

    private static String requireIdentity(String value, String name) {
        Objects.requireNonNull(value, name);
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
