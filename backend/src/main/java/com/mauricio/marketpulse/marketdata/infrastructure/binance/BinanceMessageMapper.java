package com.mauricio.marketpulse.marketdata.infrastructure.binance;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.MarketEvent;
import com.mauricio.marketpulse.marketdata.domain.TickerEvent;
import com.mauricio.marketpulse.marketdata.domain.TradeEvent;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

@Component
public class BinanceMessageMapper {

    private static final String PROVIDER = "BINANCE";
    private final ObjectMapper objectMapper;

    public BinanceMessageMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Optional<MarketEvent> map(String payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            JsonNode data = root.has("data") ? root.get("data") : root;
            if (data == null || !data.hasNonNull("e")) {
                return Optional.empty();
            }
            Instant receivedAt = Instant.now();
            return switch (data.get("e").asText()) {
                case "trade" -> Optional.of(mapTrade(data, receivedAt));
                case "24hrTicker" -> Optional.of(mapTicker(data, receivedAt));
                case "kline" -> Optional.of(mapCandle(data, receivedAt));
                default -> Optional.empty();
            };
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new BinancePayloadException("Invalid Binance market-data payload", exception);
        }
    }

    private TradeEvent mapTrade(JsonNode data, Instant receivedAt) {
        return new TradeEvent(
                PROVIDER,
                requiredText(data, "s").toUpperCase(),
                requiredLong(data, "t"),
                requiredDecimal(data, "p"),
                requiredDecimal(data, "q"),
                data.path("m").asBoolean(),
                eventTime(data),
                receivedAt
        );
    }

    private TickerEvent mapTicker(JsonNode data, Instant receivedAt) {
        return new TickerEvent(
                PROVIDER,
                requiredText(data, "s").toUpperCase(),
                requiredDecimal(data, "c"),
                requiredDecimal(data, "b"),
                requiredDecimal(data, "a"),
                requiredDecimal(data, "o"),
                requiredDecimal(data, "p"),
                requiredDecimal(data, "P"),
                requiredDecimal(data, "h"),
                requiredDecimal(data, "l"),
                requiredDecimal(data, "v"),
                requiredDecimal(data, "q"),
                eventTime(data),
                receivedAt
        );
    }

    private CandleEvent mapCandle(JsonNode data, Instant receivedAt) {
        JsonNode kline = data.path("k");
        if (kline.isMissingNode()) {
            throw new IllegalArgumentException("Missing kline object");
        }
        return new CandleEvent(
                PROVIDER,
                requiredText(data, "s").toUpperCase(),
                requiredText(kline, "i"),
                instant(kline, "t"),
                instant(kline, "T"),
                requiredDecimal(kline, "o"),
                requiredDecimal(kline, "h"),
                requiredDecimal(kline, "l"),
                requiredDecimal(kline, "c"),
                requiredDecimal(kline, "v"),
                requiredDecimal(kline, "q"),
                decimalOrZero(kline, "Q"),
                requiredLong(kline, "n"),
                requiredLong(kline, "L"),
                kline.path("x").asBoolean(false),
                eventTime(data),
                receivedAt
        );
    }

    private Instant eventTime(JsonNode data) {
        return instant(data, "E");
    }

    private Instant instant(JsonNode node, String field) {
        return Instant.ofEpochMilli(requiredLong(node, field));
    }

    private long requiredLong(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new IllegalArgumentException("Missing or invalid field: " + field);
        }
        return value.asLong();
    }

    private String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing or invalid field: " + field);
        }
        return value.asText();
    }

    private BigDecimal requiredDecimal(JsonNode node, String field) {
        String value = requiredText(node, field);
        return new BigDecimal(value);
    }

    private BigDecimal decimalOrZero(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.asText().isBlank() ? BigDecimal.ZERO : new BigDecimal(value.asText());
    }

    public static class BinancePayloadException extends RuntimeException {
        public BinancePayloadException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
