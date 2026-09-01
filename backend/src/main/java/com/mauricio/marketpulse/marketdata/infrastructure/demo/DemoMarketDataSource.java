package com.mauricio.marketpulse.marketdata.infrastructure.demo;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.application.MarketDataSource;
import com.mauricio.marketpulse.marketdata.application.MarketEventHandler;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.TickerEvent;
import com.mauricio.marketpulse.marketdata.domain.TradeEvent;
import com.mauricio.marketpulse.observability.MarketMetrics;
import com.mauricio.marketpulse.observability.SystemStatusService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@Profile("demo")
public class DemoMarketDataSource implements MarketDataSource {

    private static final Logger log = LoggerFactory.getLogger(DemoMarketDataSource.class);
    static final int DEMO_HISTORY_CANDLE_COUNT = 500;
    static final int MAX_DEMO_HISTORY_CANDLE_COUNT = 1_000;
    private static final long DEMO_HISTORY_SEED = 0x4D41524B45545055L;
    private static final long DEMO_PRICE_SEED = 0x50524943455F5345L;
    private static final long DEMO_CANDLE_SEED = 0x43414E444C455F53L;
    private static final long TRADE_ID_MINUTE_STRIDE = 1_000L;
    private static final Map<String, BigDecimal> INITIAL_PRICES = Map.of(
            "BTCUSDT", new BigDecimal("68000.00"),
            "ETHUSDT", new BigDecimal("3500.00"),
            "SOLUSDT", new BigDecimal("160.00")
    );

    private final MarketPulseProperties properties;
    private final MarketEventHandler handler;
    private final SystemStatusService statusService;
    private final MarketMetrics metrics;
    private final ScheduledExecutorService scheduler;
    private final AtomicBoolean running = new AtomicBoolean();
    private final Random random = new Random(42L);
    private final Map<String, DemoState> states = new HashMap<>();

    public DemoMarketDataSource(
            MarketPulseProperties properties,
            MarketEventHandler handler,
            SystemStatusService statusService,
            MarketMetrics metrics
    ) {
        this.properties = properties;
        this.handler = handler;
        this.statusService = statusService;
        this.metrics = metrics;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "marketpulse-demo-source");
            thread.setDaemon(true);
            return thread;
        });
        properties.getSymbols().forEach(symbol -> states.put(
                symbol,
                new DemoState(INITIAL_PRICES.getOrDefault(symbol, BigDecimal.valueOf(100)))
        ));
    }

    @Override
    public void start() {
        if (running.compareAndSet(false, true)) {
            statusService.connected(name(), true);
            metrics.upstreamConnected(true);
            bootstrapHistory(Instant.now().truncatedTo(ChronoUnit.MINUTES));
            scheduler.scheduleAtFixedRate(this::emitTick, 0, 1, TimeUnit.SECONDS);
            log.info("Deterministic demo market-data source started");
        }
    }

    private void bootstrapHistory(Instant currentMinute) {
        int historyCandleCount = Math.min(
                MAX_DEMO_HISTORY_CANDLE_COUNT,
                Math.max(DEMO_HISTORY_CANDLE_COUNT, properties.getForecast().getHistoryLimit())
        );
        properties.getSymbols().forEach(symbol -> {
            DemoState state = states.get(symbol);
            List<CandleEvent> history = generateHistory(
                    symbol,
                    state.price,
                    currentMinute,
                    historyCandleCount
            );
            history.forEach(handler::handle);
            state.applyHistory(history, currentMinute);
        });
        log.info("Bootstrapped {} deterministic demo candles for each configured symbol",
                historyCandleCount);
    }

    /**
     * Generates a reproducible, closed one-minute history ending immediately
     * before {@code currentMinute}. Keeping this helper free of wall-clock and
     * threading concerns makes the demo bootstrap independently testable.
     */
    static List<CandleEvent> generateHistory(
            String symbol,
            BigDecimal initialPrice,
            Instant currentMinute,
            int candleCount
    ) {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(initialPrice, "initialPrice");
        Objects.requireNonNull(currentMinute, "currentMinute");
        if (initialPrice.signum() <= 0) {
            throw new IllegalArgumentException("initialPrice must be positive");
        }
        if (candleCount < 1) {
            throw new IllegalArgumentException("candleCount must be positive");
        }

        Instant boundary = currentMinute.truncatedTo(ChronoUnit.MINUTES);
        Instant firstOpenTime = boundary.minus(candleCount, ChronoUnit.MINUTES);
        List<CandleEvent> history = new ArrayList<>(candleCount);

        for (int index = 0; index < candleCount; index++) {
            Instant openTime = firstOpenTime.plus(index, ChronoUnit.MINUTES);
            Instant closeTime = openTime.plus(1, ChronoUnit.MINUTES).minusMillis(1);
            Random candleRandom = new Random(seedFor(symbol, openTime, DEMO_CANDLE_SEED));

            BigDecimal openPrice = priceAt(symbol, initialPrice, openTime);
            BigDecimal closePrice = priceAt(
                    symbol,
                    initialPrice,
                    openTime.plus(1, ChronoUnit.MINUTES)
            );
            BigDecimal upperWickFactor = BigDecimal.valueOf(1 + (candleRandom.nextDouble() * 0.0008));
            BigDecimal lowerWickFactor = BigDecimal.valueOf(1 - (candleRandom.nextDouble() * 0.0008));
            BigDecimal highPrice = openPrice.max(closePrice).multiply(upperWickFactor)
                    .setScale(8, RoundingMode.HALF_UP)
                    .max(openPrice)
                    .max(closePrice);
            BigDecimal lowPrice = openPrice.min(closePrice).multiply(lowerWickFactor)
                    .setScale(8, RoundingMode.HALF_UP)
                    .min(openPrice)
                    .min(closePrice);
            BigDecimal baseVolume = BigDecimal.valueOf(0.25 + (candleRandom.nextDouble() * 4.75))
                    .setScale(8, RoundingMode.HALF_UP);
            BigDecimal quoteVolume = closePrice.multiply(baseVolume)
                    .setScale(8, RoundingMode.HALF_UP);
            BigDecimal takerBuyQuoteVolume = quoteVolume.multiply(BigDecimal.valueOf(
                            0.35 + (candleRandom.nextDouble() * 0.30)
                    ))
                    .setScale(8, RoundingMode.HALF_UP);
            long tradeCount = 50L + candleRandom.nextInt(451);
            long epochMinute = Math.floorDiv(openTime.getEpochSecond(), 60L);
            long lastTradeId = Math.addExact(
                    Math.multiplyExact(epochMinute, TRADE_ID_MINUTE_STRIDE),
                    tradeCount
            );

            history.add(new CandleEvent(
                    "DEMO",
                    symbol,
                    "1m",
                    openTime,
                    closeTime,
                    openPrice,
                    highPrice,
                    lowPrice,
                    closePrice,
                    baseVolume,
                    quoteVolume,
                    takerBuyQuoteVolume,
                    tradeCount,
                    lastTradeId,
                    true,
                    closeTime,
                    closeTime
            ));
        }

        return List.copyOf(history);
    }

    private static BigDecimal priceAt(String symbol, BigDecimal initialPrice, Instant minute) {
        Random priceRandom = new Random(seedFor(symbol, minute, DEMO_PRICE_SEED));
        BigDecimal priceFactor = BigDecimal.valueOf(
                1 + ((priceRandom.nextDouble() - 0.5) * 0.003)
        );
        return initialPrice.multiply(priceFactor).setScale(8, RoundingMode.HALF_UP);
    }

    private static long seedFor(String symbol, Instant minute, long salt) {
        long epochMinute = Math.floorDiv(minute.getEpochSecond(), 60L);
        long value = DEMO_HISTORY_SEED ^ salt;
        value ^= Integer.toUnsignedLong(symbol.hashCode()) * 0x9E3779B97F4A7C15L;
        value ^= epochMinute * 0xBF58476D1CE4E5B9L;
        value ^= value >>> 30;
        value *= 0xBF58476D1CE4E5B9L;
        value ^= value >>> 27;
        value *= 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }

    private void emitTick() {
        if (!running.get()) {
            return;
        }
        Instant now = Instant.now();
        try {
            properties.getSymbols().forEach(symbol -> emitForSymbol(symbol, states.get(symbol), now));
        } catch (RuntimeException exception) {
            metrics.processingError();
            log.warn("Demo tick failed", exception);
        }
    }

    private void emitForSymbol(String symbol, DemoState state, Instant now) {
        BigDecimal factor = BigDecimal.valueOf(1 + ((random.nextDouble() - 0.5) * 0.002));
        BigDecimal nextPrice = state.price.multiply(factor).setScale(8, RoundingMode.HALF_UP);
        BigDecimal quantity = BigDecimal.valueOf(0.01 + random.nextDouble()).setScale(8, RoundingMode.HALF_UP);
        state.tradeId++;

        handler.handle(new TradeEvent(
                name(), symbol, state.tradeId, nextPrice, quantity, random.nextBoolean(), now, now));

        state.price = nextPrice;
        state.high24h = state.high24h.max(nextPrice);
        state.low24h = state.low24h.min(nextPrice);
        state.baseVolume = state.baseVolume.add(quantity);
        state.quoteVolume = state.quoteVolume.add(nextPrice.multiply(quantity));

        BigDecimal change = nextPrice.subtract(state.open24h);
        BigDecimal changePercent = change.multiply(BigDecimal.valueOf(100))
                .divide(state.open24h, 8, RoundingMode.HALF_UP);
        BigDecimal bidPrice = nextPrice.multiply(new BigDecimal("0.99995"))
                .setScale(8, RoundingMode.HALF_UP);
        BigDecimal askPrice = nextPrice.multiply(new BigDecimal("1.00005"))
                .setScale(8, RoundingMode.HALF_UP);
        handler.handle(new TickerEvent(
                name(), symbol, nextPrice, bidPrice, askPrice, state.open24h, change, changePercent,
                state.high24h, state.low24h, state.baseVolume, state.quoteVolume, now, now));

        updateCandle(symbol, state, nextPrice, quantity, now);
    }

    private void updateCandle(String symbol, DemoState state, BigDecimal price, BigDecimal quantity, Instant now) {
        Instant currentMinute = now.truncatedTo(ChronoUnit.MINUTES);
        if (!currentMinute.equals(state.candleOpenTime)) {
            handler.handle(state.candle(symbol, true, now));
            state.resetCandle(currentMinute, price);
        }
        state.candleHigh = state.candleHigh.max(price);
        state.candleLow = state.candleLow.min(price);
        state.candleClose = price;
        state.candleBaseVolume = state.candleBaseVolume.add(quantity);
        state.candleQuoteVolume = state.candleQuoteVolume.add(price.multiply(quantity));
        state.candleTradeCount++;
        handler.handle(state.candle(symbol, false, now));
    }

    @Override
    public void stop() {
        if (running.compareAndSet(true, false)) {
            scheduler.shutdownNow();
            metrics.upstreamConnected(false);
            statusService.offline();
        }
    }

    @Override
    public String name() {
        return "DEMO";
    }

    private static final class DemoState {
        private final BigDecimal open24h;
        private BigDecimal price;
        private BigDecimal high24h;
        private BigDecimal low24h;
        private BigDecimal baseVolume = BigDecimal.ZERO;
        private BigDecimal quoteVolume = BigDecimal.ZERO;
        private long tradeId;
        private Instant candleOpenTime;
        private BigDecimal candleOpen;
        private BigDecimal candleHigh;
        private BigDecimal candleLow;
        private BigDecimal candleClose;
        private BigDecimal candleBaseVolume = BigDecimal.ZERO;
        private BigDecimal candleQuoteVolume = BigDecimal.ZERO;
        private long candleTradeCount;

        private DemoState(BigDecimal initialPrice) {
            this.open24h = initialPrice;
            this.price = initialPrice;
            this.high24h = initialPrice;
            this.low24h = initialPrice;
            resetCandle(Instant.now().truncatedTo(ChronoUnit.MINUTES), initialPrice);
        }

        private void resetCandle(Instant openTime, BigDecimal openPrice) {
            this.candleOpenTime = openTime;
            this.candleOpen = openPrice;
            this.candleHigh = openPrice;
            this.candleLow = openPrice;
            this.candleClose = openPrice;
            this.candleBaseVolume = BigDecimal.ZERO;
            this.candleQuoteVolume = BigDecimal.ZERO;
            this.candleTradeCount = 0;
        }

        private void applyHistory(List<CandleEvent> history, Instant currentMinute) {
            CandleEvent latest = history.get(history.size() - 1);
            this.price = latest.closePrice();
            this.high24h = history.stream()
                    .map(CandleEvent::highPrice)
                    .reduce(latest.closePrice(), BigDecimal::max);
            this.low24h = history.stream()
                    .map(CandleEvent::lowPrice)
                    .reduce(latest.closePrice(), BigDecimal::min);
            this.baseVolume = history.stream()
                    .map(CandleEvent::baseVolume)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            this.quoteVolume = history.stream()
                    .map(CandleEvent::quoteVolume)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            this.tradeId = latest.lastTradeId();
            resetCandle(currentMinute, latest.closePrice());
        }

        private CandleEvent candle(String symbol, boolean closed, Instant eventTime) {
            return new CandleEvent(
                    "DEMO", symbol, "1m", candleOpenTime,
                    candleOpenTime.plus(1, ChronoUnit.MINUTES).minusMillis(1),
                    candleOpen, candleHigh, candleLow, candleClose,
                    candleBaseVolume, candleQuoteVolume, BigDecimal.ZERO,
                    candleTradeCount, tradeId, closed, eventTime, Instant.now());
        }
    }
}
