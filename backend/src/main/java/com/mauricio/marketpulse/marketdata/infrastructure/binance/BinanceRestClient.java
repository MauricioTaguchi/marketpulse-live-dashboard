package com.mauricio.marketpulse.marketdata.infrastructure.binance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Component
@Profile("!demo")
public class BinanceRestClient {

    private final MarketPulseProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final Clock clock;

    @Autowired
    public BinanceRestClient(MarketPulseProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, HttpClient.newBuilder()
                .connectTimeout(properties.getBinance().getConnectTimeout())
                .build(), Clock.systemUTC());
    }

    BinanceRestClient(MarketPulseProperties properties, ObjectMapper objectMapper, HttpClient httpClient, Clock clock) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.clock = clock;
    }

    public List<CandleEvent> fetchLatestCandles(String symbol, String interval, int requestedLimit) {
        int limit = Math.max(1, Math.min(requestedLimit, 1000));
        String encodedSymbol = URLEncoder.encode(symbol.toUpperCase(), StandardCharsets.UTF_8);
        String encodedInterval = URLEncoder.encode(interval, StandardCharsets.UTF_8);
        // Binance includes the open candle by default. Freeze the inclusive end
        // before dispatch so crossing a minute boundary cannot finalize a partial row.
        Instant lastClose = clock.instant().truncatedTo(ChronoUnit.MINUTES).minusMillis(1);
        URI uri = URI.create(properties.getBinance().getRestBaseUrl()
                + "/api/v3/klines?symbol=" + encodedSymbol
                + "&interval=" + encodedInterval
                + "&limit=" + limit
                + "&endTime=" + lastClose.toEpochMilli());

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(properties.getBinance().getConnectTimeout())
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new BinanceRestException("Binance REST returned HTTP " + response.statusCode());
            }
            return mapCandles(response.body(), symbol.toUpperCase(), interval, lastClose);
        } catch (IOException exception) {
            throw new BinanceRestException("Unable to read Binance REST response", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BinanceRestException("Binance REST request interrupted", exception);
        }
    }

    private List<CandleEvent> mapCandles(String json, String symbol, String interval, Instant lastClose)
            throws IOException {
        JsonNode root = objectMapper.readTree(json);
        if (!root.isArray()) {
            throw new BinanceRestException("Unexpected Binance kline response");
        }
        Instant receivedAt = clock.instant();
        List<CandleEvent> result = new ArrayList<>(root.size());
        for (JsonNode row : root) {
            if (!row.isArray() || row.size() < 11) {
                continue;
            }
            Instant closeTime = Instant.ofEpochMilli(row.get(6).asLong());
            if (closeTime.isAfter(lastClose) || !closeTime.isBefore(receivedAt)) {
                continue;
            }
            result.add(new CandleEvent(
                    "BINANCE",
                    symbol,
                    interval,
                    Instant.ofEpochMilli(row.get(0).asLong()),
                    closeTime,
                    decimal(row, 1),
                    decimal(row, 2),
                    decimal(row, 3),
                    decimal(row, 4),
                    decimal(row, 5),
                    decimal(row, 7),
                    decimal(row, 10),
                    row.get(8).asLong(),
                    -1,
                    true,
                    closeTime,
                    receivedAt
            ));
        }
        return List.copyOf(result);
    }

    private BigDecimal decimal(JsonNode row, int index) {
        return new BigDecimal(row.get(index).asText());
    }

    public static class BinanceRestException extends RuntimeException {
        public BinanceRestException(String message) {
            super(message);
        }

        public BinanceRestException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
