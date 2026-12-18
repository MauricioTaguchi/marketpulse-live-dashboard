package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.KpiSnapshot;
import com.mauricio.marketpulse.marketdata.domain.MarketSnapshot;
import com.mauricio.marketpulse.marketdata.domain.TradeEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe, bounded event-time store used to feed {@link KpiEngine}.
 */
@Service
public final class KpiService {

    public static final int DEFAULT_MAX_MARKETS = 256;
    public static final int DEFAULT_MAX_CANDLES_PER_MARKET = KpiEngine.VOLATILITY_CANDLE_COUNT;
    public static final int DEFAULT_MAX_TRADES_PER_MARKET = 50_000;

    private final KpiEngine engine;
    private final Clock clock;
    private final int maxMarkets;
    private final int maxCandlesPerMarket;
    private final int maxTradesPerMarket;
    private final ConcurrentMap<MarketKey, MarketWindow> windows = new ConcurrentHashMap<>();
    private final Object windowCreationMonitor = new Object();

    @Autowired
    public KpiService(KpiEngine engine) {
        this(
                engine,
                Clock.systemUTC(),
                DEFAULT_MAX_MARKETS,
                DEFAULT_MAX_CANDLES_PER_MARKET,
                DEFAULT_MAX_TRADES_PER_MARKET
        );
    }

    public KpiService(
            KpiEngine engine,
            Clock clock,
            int maxMarkets,
            int maxCandlesPerMarket,
            int maxTradesPerMarket
    ) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (maxMarkets < 1) {
            throw new IllegalArgumentException("maxMarkets must be positive");
        }
        if (maxCandlesPerMarket < KpiEngine.VOLATILITY_CANDLE_COUNT) {
            throw new IllegalArgumentException("maxCandlesPerMarket must be at least 61");
        }
        if (maxTradesPerMarket < 1) {
            throw new IllegalArgumentException("maxTradesPerMarket must be positive");
        }
        this.maxMarkets = maxMarkets;
        this.maxCandlesPerMarket = maxCandlesPerMarket;
        this.maxTradesPerMarket = maxTradesPerMarket;
    }

    /** Stores a snapshot if it is newer than the current market snapshot. */
    public boolean onSnapshot(MarketSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        requireMarketIdentity(snapshot.provider(), snapshot.symbol());
        return window(snapshot.provider(), snapshot.symbol(), snapshot.sourceEventTime())
                .onSnapshot(snapshot);
    }

    /** Stores only closed one-minute candles, deduplicated by open time. */
    public boolean onCandle(CandleEvent candle) {
        Objects.requireNonNull(candle, "candle");
        if (!candle.closed() || !"1m".equals(candle.interval())) {
            return false;
        }
        return window(candle.provider(), candle.symbol(), candle.sourceEventTime())
                .onCandle(candle);
    }

    /** Stores a valid trade once, deduplicated by trade ID inside its market. */
    public boolean onTrade(TradeEvent trade) {
        Objects.requireNonNull(trade, "trade");
        if (!isPositive(trade.price()) || !isPositive(trade.quantity())) {
            return false;
        }
        return window(trade.provider(), trade.symbol(), trade.sourceEventTime())
                .onTrade(trade);
    }

    /** Computes current KPIs against the injected UTC clock. */
    public Optional<KpiSnapshot> current(String provider, String symbol) {
        return current(provider, symbol, clock.instant());
    }

    /**
     * Computes current KPIs and advances retention using {@code asOf} as the
     * event-time watermark. A market without a snapshot has no KPI contract.
     */
    public Optional<KpiSnapshot> current(String provider, String symbol, Instant asOf) {
        Objects.requireNonNull(asOf, "asOf");
        MarketKey key = new MarketKey(provider, symbol);
        MarketWindow state = windows.get(key);
        if (state == null) {
            return Optional.empty();
        }

        WindowSnapshot input = state.snapshot(asOf);
        if (input.marketSnapshot() == null) {
            return Optional.empty();
        }
        return Optional.of(engine.compute(
                input.marketSnapshot(),
                input.candles(),
                input.trades(),
                asOf,
                input.tradeWindowTruncated()
        ));
    }

    /** Advances cleanup for all markets without computing KPIs. */
    public void pruneAt(Instant eventTimeWatermark) {
        Objects.requireNonNull(eventTimeWatermark, "eventTimeWatermark");
        windows.values().forEach(window -> window.advanceTo(eventTimeWatermark));
    }

    public int retainedMarketCount() {
        return windows.size();
    }

    public int retainedCandleCount(String provider, String symbol) {
        MarketWindow window = windows.get(new MarketKey(provider, symbol));
        return window == null ? 0 : window.candleCount();
    }

    public int retainedTradeCount(String provider, String symbol) {
        MarketWindow window = windows.get(new MarketKey(provider, symbol));
        return window == null ? 0 : window.tradeCount();
    }

    public void clear() {
        windows.clear();
    }

    private MarketWindow window(String provider, String symbol, Instant sourceEventTime) {
        MarketKey key = new MarketKey(provider, symbol);
        MarketWindow existing = windows.get(key);
        if (existing != null) {
            return existing;
        }

        synchronized (windowCreationMonitor) {
            existing = windows.get(key);
            if (existing != null) {
                return existing;
            }
            if (windows.size() >= maxMarkets) {
                evictOldestMarket();
            }
            MarketWindow created = new MarketWindow(
                    maxCandlesPerMarket,
                    maxTradesPerMarket,
                    sourceEventTime
            );
            windows.put(key, created);
            return created;
        }
    }

    private void evictOldestMarket() {
        windows.entrySet().stream()
                .min(Comparator.comparing(entry -> entry.getValue().watermark()))
                .ifPresent(entry -> windows.remove(entry.getKey(), entry.getValue()));
    }

    private static void requireMarketIdentity(String provider, String symbol) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(symbol, "symbol");
    }

    private static boolean isPositive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private record MarketKey(String provider, String symbol) {
        private MarketKey {
            requireMarketIdentity(provider, symbol);
        }
    }

    private record WindowSnapshot(
            MarketSnapshot marketSnapshot,
            List<CandleEvent> candles,
            List<TradeEvent> trades,
            boolean tradeWindowTruncated
    ) {
    }

    private static final class MarketWindow {

        private static final Comparator<TradeEvent> TRADE_EVENT_TIME_ORDER = Comparator
                .comparing(TradeEvent::sourceEventTime)
                .thenComparingLong(TradeEvent::tradeId);

        private final int maxCandles;
        private final int maxTrades;
        private final NavigableMap<Instant, CandleEvent> candles = new TreeMap<>();
        private final Map<Long, TradeEvent> tradesById = new HashMap<>();
        private final PriorityQueue<TradeEvent> tradesByEventTime =
                new PriorityQueue<>(TRADE_EVENT_TIME_ORDER);
        private MarketSnapshot snapshot;
        private Instant watermark;
        private Instant latestCapacityEviction;

        private MarketWindow(int maxCandles, int maxTrades, Instant initialWatermark) {
            this.maxCandles = maxCandles;
            this.maxTrades = maxTrades;
            this.watermark = Objects.requireNonNull(initialWatermark, "initialWatermark");
        }

        private synchronized boolean onSnapshot(MarketSnapshot candidate) {
            advanceTo(candidate.sourceEventTime());
            if (snapshot == null || isNewer(candidate, snapshot)) {
                snapshot = candidate;
                return true;
            }
            return false;
        }

        private synchronized boolean onCandle(CandleEvent candidate) {
            advanceTo(candidate.sourceEventTime());
            CandleEvent current = candles.get(candidate.openTime());
            if (current != null && !isNewer(candidate, current)) {
                return false;
            }

            candles.put(candidate.openTime(), candidate);
            while (candles.size() > maxCandles) {
                candles.pollFirstEntry();
            }
            return true;
        }

        private synchronized boolean onTrade(TradeEvent trade) {
            advanceTo(trade.sourceEventTime());
            Instant cutoff = watermark.minus(KpiEngine.TRADE_WINDOW);
            if (!trade.sourceEventTime().isAfter(cutoff) || tradesById.containsKey(trade.tradeId())) {
                return false;
            }

            tradesById.put(trade.tradeId(), trade);
            tradesByEventTime.add(trade);
            trimTradesToCapacity();
            return tradesById.containsKey(trade.tradeId());
        }

        private synchronized WindowSnapshot snapshot(Instant asOf) {
            advanceTo(asOf);
            // An evicted trade matters until the exclusive lower bound passes it.
            boolean truncated = latestCapacityEviction != null
                    && latestCapacityEviction.isAfter(asOf.minus(KpiEngine.TRADE_WINDOW));
            return new WindowSnapshot(
                    snapshot,
                    List.copyOf(candles.values()),
                    truncated ? List.of() : List.copyOf(tradesById.values()),
                    truncated
            );
        }

        private synchronized void advanceTo(Instant eventTime) {
            if (eventTime.isAfter(watermark)) {
                watermark = eventTime;
            }
            Instant cutoff = watermark.minus(KpiEngine.TRADE_WINDOW);
            while (!tradesByEventTime.isEmpty()
                    && !tradesByEventTime.peek().sourceEventTime().isAfter(cutoff)) {
                TradeEvent expired = tradesByEventTime.remove();
                tradesById.remove(expired.tradeId(), expired);
            }
        }

        private void trimTradesToCapacity() {
            while (tradesById.size() > maxTrades) {
                TradeEvent oldest = tradesByEventTime.remove();
                tradesById.remove(oldest.tradeId(), oldest);
                if (latestCapacityEviction == null || oldest.sourceEventTime().isAfter(latestCapacityEviction)) {
                    latestCapacityEviction = oldest.sourceEventTime();
                }
            }
        }

        private synchronized int candleCount() {
            return candles.size();
        }

        private synchronized int tradeCount() {
            return tradesById.size();
        }

        private synchronized Instant watermark() {
            return watermark;
        }

        private static boolean isNewer(MarketSnapshot candidate, MarketSnapshot current) {
            int versionComparison = Long.compare(candidate.version(), current.version());
            return versionComparison > 0
                    || (versionComparison == 0
                    && candidate.sourceEventTime().isAfter(current.sourceEventTime()));
        }

        private static boolean isNewer(CandleEvent candidate, CandleEvent current) {
            int sequenceComparison = Long.compare(candidate.sourceSequence(), current.sourceSequence());
            return sequenceComparison > 0
                    || (sequenceComparison == 0
                    && candidate.sourceEventTime().isAfter(current.sourceEventTime()));
        }
    }
}
