package com.mauricio.marketpulse.marketdata.infrastructure.binance;

import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.application.MarketDataSource;
import com.mauricio.marketpulse.marketdata.application.MarketEventHandler;
import com.mauricio.marketpulse.observability.MarketMetrics;
import com.mauricio.marketpulse.observability.SystemStatusService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Component
@Profile("!demo")
public class BinanceMarketDataSource implements MarketDataSource {

    private static final Logger log = LoggerFactory.getLogger(BinanceMarketDataSource.class);

    private final MarketPulseProperties properties;
    private final BinanceMessageMapper mapper;
    private final MarketEventHandler handler;
    private final SystemStatusService statusService;
    private final MarketMetrics metrics;
    private final HttpClient httpClient;
    private final ScheduledExecutorService scheduler;
    private final AtomicReference<WebSocket> currentSocket = new AtomicReference<>();
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicInteger reconnectAttempt = new AtomicInteger();
    private final AtomicLong generation = new AtomicLong();

    @Autowired
    public BinanceMarketDataSource(
            MarketPulseProperties properties,
            BinanceMessageMapper mapper,
            MarketEventHandler handler,
            SystemStatusService statusService,
            MarketMetrics metrics
    ) {
        this(
                properties,
                mapper,
                handler,
                statusService,
                metrics,
                HttpClient.newBuilder()
                        .connectTimeout(properties.getBinance().getConnectTimeout())
                        .build(),
                newControlScheduler()
        );
    }

    BinanceMarketDataSource(
            MarketPulseProperties properties,
            BinanceMessageMapper mapper,
            MarketEventHandler handler,
            SystemStatusService statusService,
            MarketMetrics metrics,
            HttpClient httpClient,
            ScheduledExecutorService scheduler
    ) {
        this.properties = properties;
        this.mapper = mapper;
        this.handler = handler;
        this.statusService = statusService;
        this.metrics = metrics;
        this.httpClient = httpClient;
        this.scheduler = scheduler;
    }

    private static ScheduledExecutorService newControlScheduler() {
        return Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "binance-websocket-control");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Override
    public void start() {
        if (running.compareAndSet(false, true)) {
            long connectionGeneration = generation.incrementAndGet();
            scheduleConnect(Duration.ZERO, connectionGeneration);
        }
    }

    private void scheduleConnect(Duration delay, long connectionGeneration) {
        scheduler.schedule(
                () -> connect(connectionGeneration),
                Math.max(0, delay.toMillis()),
                TimeUnit.MILLISECONDS
        );
    }

    private void connect(long connectionGeneration) {
        if (!running.get() || generation.get() != connectionGeneration) {
            return;
        }
        URI uri = combinedStreamUri();
        statusService.reconnecting(name());
        log.info("Connecting to Binance market-data stream with generation {}", connectionGeneration);
        httpClient.newWebSocketBuilder()
                .connectTimeout(properties.getBinance().getConnectTimeout())
                .buildAsync(uri, new BinanceListener(connectionGeneration))
                .whenComplete((webSocket, error) -> {
                    if (error != null) {
                        log.warn("Binance WebSocket connection failed: {}", error.getMessage());
                        reconnect(connectionGeneration);
                    }
                });
    }

    private URI combinedStreamUri() {
        String streams = properties.getSymbols().stream()
                .flatMap(symbol -> {
                    String normalized = symbol.toLowerCase(Locale.ROOT);
                    return java.util.stream.Stream.of(
                            normalized + "@trade",
                            normalized + "@ticker",
                            normalized + "@kline_1m"
                    );
                })
                .collect(Collectors.joining("/"));
        return URI.create(properties.getBinance().getWebsocketBaseUrl() + streams);
    }

    private void connected(WebSocket webSocket, long connectionGeneration) {
        if (!running.get() || generation.get() != connectionGeneration) {
            webSocket.abort();
            return;
        }
        WebSocket previous = currentSocket.getAndSet(webSocket);
        if (previous != null && previous != webSocket) {
            previous.sendClose(WebSocket.NORMAL_CLOSURE, "replaced");
        }
        reconnectAttempt.set(0);
        metrics.upstreamConnected(true);
        statusService.connected(name(), false);
        long rotationMillis = properties.getBinance().getRotationInterval().toMillis();
        scheduler.schedule(() -> rotate(connectionGeneration), rotationMillis, TimeUnit.MILLISECONDS);
    }

    private void rotate(long connectionGeneration) {
        if (running.get() && generation.get() == connectionGeneration) {
            WebSocket socket = currentSocket.get();
            if (socket != null) {
                log.info("Rotating Binance WebSocket connection before provider 24-hour limit");
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "scheduled rotation");
            }
        }
    }

    void reconnect(long connectionGeneration) {
        if (!running.get()
                || !generation.compareAndSet(connectionGeneration, connectionGeneration + 1)) {
            return;
        }
        currentSocket.set(null);
        metrics.upstreamConnected(false);
        metrics.reconnect();
        statusService.reconnecting(name());
        int attempt = reconnectAttempt.getAndIncrement();
        long cap = properties.getBinance().getReconnectMaxDelay().toMillis();
        long exponential = Math.min(cap, 1000L << Math.min(attempt, 5));
        long jitter = ThreadLocalRandom.current().nextLong(0, 251);
        scheduleConnect(
                Duration.ofMillis(Math.min(cap, exponential + jitter)),
                connectionGeneration + 1
        );
    }

    @Override
    public void stop() {
        if (running.compareAndSet(true, false)) {
            WebSocket socket = currentSocket.getAndSet(null);
            if (socket != null) {
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "application shutdown");
            }
            scheduler.shutdownNow();
            metrics.upstreamConnected(false);
            statusService.offline();
        }
    }

    @PreDestroy
    public void destroy() {
        stop();
    }

    @Override
    public String name() {
        return "BINANCE";
    }

    private final class BinanceListener implements WebSocket.Listener {
        private final long connectionGeneration;
        private final StringBuilder fragments = new StringBuilder();

        private BinanceListener(long connectionGeneration) {
            this.connectionGeneration = connectionGeneration;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            connected(webSocket, connectionGeneration);
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            fragments.append(data);
            if (last) {
                String payload = fragments.toString();
                fragments.setLength(0);
                try {
                    mapper.map(payload).ifPresent(handler::handle);
                } catch (RuntimeException exception) {
                    metrics.processingError();
                    log.warn("Discarding invalid Binance payload: {}", exception.getMessage());
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onPing(WebSocket webSocket, ByteBuffer message) {
            webSocket.request(1);
            return webSocket.sendPong(message);
        }

        @Override
        public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            log.info("Binance WebSocket closed: code={}, reason={}", statusCode, reason);
            reconnect(connectionGeneration);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            log.warn("Binance WebSocket error: {}", error.getMessage());
            reconnect(connectionGeneration);
        }
    }
}
