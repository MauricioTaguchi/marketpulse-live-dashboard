package com.mauricio.marketpulse.realtime;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.ForecastSnapshot;
import com.mauricio.marketpulse.marketdata.domain.KpiSnapshot;
import com.mauricio.marketpulse.marketdata.domain.MarketSnapshot;
import com.mauricio.marketpulse.marketdata.domain.TradeEvent;
import com.mauricio.marketpulse.observability.SystemStatusSnapshot;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class RealtimePublisher {

    private final SimpMessagingTemplate messagingTemplate;
    private final Map<String, AtomicLong> versions = new ConcurrentHashMap<>();
    private final Map<String, TradeEvent> pendingTrades = new ConcurrentHashMap<>();

    public RealtimePublisher(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    public void publishSnapshot(MarketSnapshot snapshot) {
        long version = snapshot.version();
        versions.computeIfAbsent(key(snapshot.symbol(), "MARKET_SNAPSHOT"), ignored -> new AtomicLong())
                .accumulateAndGet(version, Math::max);
        send(snapshot.symbol(), "snapshot", "MARKET_SNAPSHOT", version, snapshot);
    }

    public void publishCandle(CandleEvent candle) {
        long version = nextVersion(candle.symbol(), "CANDLE");
        send(candle.symbol(), "candle", "CANDLE", version, candle);
    }

    public void queueTrade(TradeEvent trade) {
        pendingTrades.put(trade.symbol(), trade);
    }

    @Scheduled(fixedRate = 250)
    public void flushLatestTrades() {
        pendingTrades.forEach((symbol, trade) -> {
            if (pendingTrades.remove(symbol, trade)) {
                long version = nextVersion(symbol, "TRADE");
                send(symbol, "trades", "TRADE", version, trade);
            }
        });
    }

    public void publishKpi(KpiSnapshot kpi) {
        long version = nextVersion(kpi.symbol(), "KPI");
        send(kpi.symbol(), "kpis", "KPI", version, kpi);
    }

    public void publishForecast(ForecastSnapshot forecast) {
        long version = nextVersion(forecast.symbol(), "FORECAST");
        send(forecast.symbol(), "forecast", "FORECAST", version, forecast);
    }

    public void publishSystem(SystemStatusSnapshot status) {
        long version = nextVersion("SYSTEM", "SYSTEM_STATUS");
        MessageEnvelope<SystemStatusSnapshot> envelope = new MessageEnvelope<>(
                1, "SYSTEM_STATUS", null, version, Instant.now(), status);
        messagingTemplate.convertAndSend("/topic/system/status", envelope);
    }

    private void send(String symbol, String destinationSuffix, String type, long version, Object data) {
        MessageEnvelope<Object> envelope = new MessageEnvelope<>(1, type, symbol, version, Instant.now(), data);
        messagingTemplate.convertAndSend("/topic/market/" + symbol + '/' + destinationSuffix, envelope);
    }

    private long nextVersion(String symbol, String type) {
        return versions.computeIfAbsent(key(symbol, type), ignored -> new AtomicLong()).incrementAndGet();
    }

    private String key(String symbol, String type) {
        return symbol + ':' + type;
    }
}
