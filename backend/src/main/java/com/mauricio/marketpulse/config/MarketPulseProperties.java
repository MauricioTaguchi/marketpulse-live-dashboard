package com.mauricio.marketpulse.config;

import com.mauricio.marketpulse.marketdata.application.ForecastEngine;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Validated
@ConfigurationProperties(prefix = "marketpulse")
public class MarketPulseProperties {

    @NotEmpty
    private List<String> symbols = new ArrayList<>(List.of("BTCUSDT", "ETHUSDT", "SOLUSDT"));

    @Min(1)
    @Max(1000)
    private int bootstrapLimit = 500;

    @Valid
    private Binance binance = new Binance();

    @Valid
    private Cors cors = new Cors();

    @Valid
    private Cache cache = new Cache();

    @Valid
    private Forecast forecast = new Forecast();

    public List<String> getSymbols() {
        return symbols;
    }

    public void setSymbols(List<String> symbols) {
        this.symbols = symbols.stream().map(String::toUpperCase).toList();
    }

    public int getBootstrapLimit() {
        return bootstrapLimit;
    }

    public void setBootstrapLimit(int bootstrapLimit) {
        this.bootstrapLimit = bootstrapLimit;
    }

    public Binance getBinance() {
        return binance;
    }

    public void setBinance(Binance binance) {
        this.binance = binance;
    }

    public Cors getCors() {
        return cors;
    }

    public void setCors(Cors cors) {
        this.cors = cors;
    }

    public Cache getCache() {
        return cache;
    }

    public void setCache(Cache cache) {
        this.cache = cache;
    }

    public Forecast getForecast() {
        return forecast;
    }

    public void setForecast(Forecast forecast) {
        this.forecast = forecast;
    }

    public static class Binance {
        @NotBlank
        private String websocketBaseUrl = "wss://data-stream.binance.vision/stream?streams=";
        @NotBlank
        private String restBaseUrl = "https://data-api.binance.vision";
        private Duration connectTimeout = Duration.ofSeconds(10);
        private Duration rotationInterval = Duration.ofHours(23).plusMinutes(30);
        private Duration reconnectMaxDelay = Duration.ofSeconds(30);

        public String getWebsocketBaseUrl() {
            return websocketBaseUrl;
        }

        public void setWebsocketBaseUrl(String websocketBaseUrl) {
            this.websocketBaseUrl = websocketBaseUrl;
        }

        public String getRestBaseUrl() {
            return restBaseUrl;
        }

        public void setRestBaseUrl(String restBaseUrl) {
            this.restBaseUrl = restBaseUrl;
        }

        public Duration getConnectTimeout() {
            return connectTimeout;
        }

        public void setConnectTimeout(Duration connectTimeout) {
            this.connectTimeout = connectTimeout;
        }

        public Duration getRotationInterval() {
            return rotationInterval;
        }

        public void setRotationInterval(Duration rotationInterval) {
            this.rotationInterval = rotationInterval;
        }

        public Duration getReconnectMaxDelay() {
            return reconnectMaxDelay;
        }

        public void setReconnectMaxDelay(Duration reconnectMaxDelay) {
            this.reconnectMaxDelay = reconnectMaxDelay;
        }
    }

    public static class Cors {
        @NotEmpty
        private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:5173", "http://localhost:3000"));

        public List<String> getAllowedOrigins() {
            return allowedOrigins;
        }

        public void setAllowedOrigins(List<String> allowedOrigins) {
            this.allowedOrigins = allowedOrigins;
        }
    }

    public static class Cache {
        private Duration snapshotTtl = Duration.ofSeconds(30);
        private Duration candleTtl = Duration.ofMinutes(5);

        public Duration getSnapshotTtl() {
            return snapshotTtl;
        }

        public void setSnapshotTtl(Duration snapshotTtl) {
            this.snapshotTtl = snapshotTtl;
        }

        public Duration getCandleTtl() {
            return candleTtl;
        }

        public void setCandleTtl(Duration candleTtl) {
            this.candleTtl = candleTtl;
        }
    }

    public static class Forecast {
        private boolean enabled = true;

        @Min(ForecastEngine.MINIMUM_HISTORY)
        @Max(1000)
        private int historyLimit = 500;

        @Min(ForecastEngine.MINIMUM_HISTORY)
        @Max(1000)
        private int minimumHistory = ForecastEngine.MINIMUM_HISTORY;

        @NotNull
        private Duration refreshInterval = Duration.ofSeconds(15);

        @NotNull
        private Duration maxDataAge = Duration.ofMinutes(3);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getHistoryLimit() {
            return historyLimit;
        }

        public void setHistoryLimit(int historyLimit) {
            this.historyLimit = historyLimit;
        }

        public int getMinimumHistory() {
            return minimumHistory;
        }

        public void setMinimumHistory(int minimumHistory) {
            this.minimumHistory = minimumHistory;
        }

        public Duration getRefreshInterval() {
            return refreshInterval;
        }

        public void setRefreshInterval(Duration refreshInterval) {
            this.refreshInterval = refreshInterval;
        }

        public Duration getMaxDataAge() {
            return maxDataAge;
        }

        public void setMaxDataAge(Duration maxDataAge) {
            this.maxDataAge = maxDataAge;
        }

        @AssertTrue(message = "forecast history-limit must be greater than or equal to minimum-history")
        public boolean isHistoryWindowValid() {
            return historyLimit >= minimumHistory;
        }

        @AssertTrue(message = "forecast refresh-interval must be positive")
        public boolean isRefreshIntervalValid() {
            return refreshInterval != null && !refreshInterval.isZero() && !refreshInterval.isNegative();
        }

        @AssertTrue(message = "forecast max-data-age must be positive")
        public boolean isMaxDataAgeValid() {
            return maxDataAge != null && !maxDataAge.isZero() && !maxDataAge.isNegative();
        }
    }
}
