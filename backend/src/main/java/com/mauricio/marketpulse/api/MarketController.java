package com.mauricio.marketpulse.api;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.application.KpiService;
import com.mauricio.marketpulse.marketdata.application.ForecastService;
import com.mauricio.marketpulse.marketdata.application.MarketDataSource;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.ForecastSnapshot;
import com.mauricio.marketpulse.marketdata.domain.KpiSnapshot;
import com.mauricio.marketpulse.marketdata.domain.MarketDescriptor;
import com.mauricio.marketpulse.marketdata.domain.MarketSnapshot;
import com.mauricio.marketpulse.persistence.CandleRepository;
import com.mauricio.marketpulse.persistence.HotStateStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/markets")
public class MarketController {

    private final MarketPulseProperties properties;
    private final MarketDataSource dataSource;
    private final HotStateStore hotStateStore;
    private final CandleRepository candleRepository;
    private final KpiService kpiService;
    private final ForecastService forecastService;
    private final Set<String> allowedSymbols;

    public MarketController(
            MarketPulseProperties properties,
            MarketDataSource dataSource,
            HotStateStore hotStateStore,
            CandleRepository candleRepository,
            KpiService kpiService,
            ForecastService forecastService
    ) {
        this.properties = properties;
        this.dataSource = dataSource;
        this.hotStateStore = hotStateStore;
        this.candleRepository = candleRepository;
        this.kpiService = kpiService;
        this.forecastService = forecastService;
        this.allowedSymbols = properties.getSymbols().stream()
                .map(String::toUpperCase)
                .collect(Collectors.toUnmodifiableSet());
    }

    @GetMapping
    public List<MarketDescriptor> markets() {
        return properties.getSymbols().stream()
                .map(String::toUpperCase)
                .map(symbol -> new MarketDescriptor(
                        dataSource.name(),
                        symbol,
                        baseAsset(symbol),
                        quoteAsset(symbol),
                        true
                ))
                .toList();
    }

    @GetMapping("/{symbol}/snapshot")
    public MarketSnapshot snapshot(@PathVariable String symbol) {
        String normalized = requireSymbol(symbol);
        return hotStateStore.getSnapshot(normalized)
                .orElseThrow(() -> new MarketDataUnavailableException(
                        "No live snapshot is available for " + normalized));
    }

    @GetMapping("/{symbol}/candles")
    public List<CandleResponse> candles(
            @PathVariable String symbol,
            @RequestParam(defaultValue = "1m") String interval,
            @RequestParam(defaultValue = "500") int limit
    ) {
        String normalized = requireSymbol(symbol);
        if (!"1m".equals(interval)) {
            throw new IllegalArgumentException("Only interval=1m is currently supported");
        }
        int effectiveLimit = Math.max(1, Math.min(limit, 1000));
        String provider = dataSource.name();
        List<CandleEvent> result = new ArrayList<>(
                candleRepository.findLatest(provider, normalized, interval, effectiveLimit));
        hotStateStore.getCurrentCandle(normalized, interval)
                .filter(candle -> provider.equals(candle.provider()) && normalized.equals(candle.symbol())
                        && interval.equals(candle.interval()))
                .ifPresent(current -> {
                    // REST reconciliation can close the minute while Redis still holds an open update.
                    boolean confirmed = result.stream()
                            .anyMatch(existing -> existing.openTime().equals(current.openTime()));
                    if (!confirmed) {
                        result.add(current);
                    }
                });
        result.sort(Comparator.comparing(CandleEvent::openTime));
        if (result.size() > effectiveLimit) {
            return result.subList(result.size() - effectiveLimit, result.size())
                    .stream().map(CandleResponse::from).toList();
        }
        return result.stream().map(CandleResponse::from).toList();
    }

    @GetMapping("/{symbol}/kpis")
    public KpiSnapshot kpis(@PathVariable String symbol) {
        String normalized = requireSymbol(symbol);
        MarketSnapshot snapshot = hotStateStore.getSnapshot(normalized)
                .orElseThrow(() -> new MarketDataUnavailableException(
                        "No live snapshot is available for " + normalized));
        return kpiService.current(snapshot.provider(), normalized)
                .orElseThrow(() -> new MarketDataUnavailableException(
                        "KPIs are not available for " + normalized));
    }

    @GetMapping("/{symbol}/forecast")
    public ForecastSnapshot forecast(@PathVariable String symbol) {
        String normalized = requireSymbol(symbol);
        return forecastService.current(dataSource.name(), normalized);
    }

    private String requireSymbol(String symbol) {
        String normalized = symbol.toUpperCase(Locale.ROOT);
        if (!allowedSymbols.contains(normalized)) {
            throw new MarketNotFoundException("Unsupported market symbol: " + normalized);
        }
        return normalized;
    }

    private String quoteAsset(String symbol) {
        return symbol.endsWith("USDT") ? "USDT" : "UNKNOWN";
    }

    private String baseAsset(String symbol) {
        String quote = quoteAsset(symbol);
        return "UNKNOWN".equals(quote) ? symbol : symbol.substring(0, symbol.length() - quote.length());
    }
}
