package com.mauricio.marketpulse.marketdata.infrastructure.binance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.application.ForecastEngine;
import com.mauricio.marketpulse.marketdata.domain.ForecastStatus;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BinanceRestClientTest {
    private static final Instant MINUTE = Instant.parse("2026-11-01T00:00:00Z");

    @Test
    void theMinimumRequestReturnsEnoughClosedCandlesAtMidnight() throws Exception {
        HttpClient http = mock(HttpClient.class);
        when(http.send(any(), any())).thenAnswer(call -> {
            HttpRequest request = call.getArgument(0);
            String query = request.uri().getQuery();
            assertTrue(query.contains("limit=300"));
            assertTrue(query.contains("endTime=" + MINUTE.minusMillis(1).toEpochMilli()));
            return response(-300, -1);
        });

        var client = client(http, Clock.fixed(MINUTE, ZoneOffset.UTC));
        var history = client.fetchLatestCandles("BTCUSDT", "1m", 300);
        assertEquals(300, history.size());
        assertEquals(MINUTE.minusMillis(1), history.get(299).closeTime());
        var forecast = new ForecastEngine().forecast(
                "BINANCE", "BTCUSDT", history, MINUTE, 300, Duration.ofMinutes(3));
        assertEquals(ForecastStatus.READY, forecast.status());
    }

    @Test
    void aDelayedResponseCannotTurnTheOpenCandleIntoAConfirmedClose() throws Exception {
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(MINUTE.plusMillis(59_990), MINUTE.plusMillis(60_010));
        HttpClient http = mock(HttpClient.class);
        when(http.send(any(), any())).thenAnswer(call -> response(-1, 0));

        var history = client(http, clock).fetchLatestCandles("BTCUSDT", "1m", 2);
        assertEquals(1, history.size());
        assertEquals(MINUTE.minusSeconds(60), history.get(0).openTime());
        assertEquals(MINUTE.plusMillis(60_010), history.get(0).receivedAt());
    }

    private BinanceRestClient client(HttpClient http, Clock clock) {
        var properties = new MarketPulseProperties();
        properties.getBinance().setRestBaseUrl("https://example.invalid");
        return new BinanceRestClient(properties, new ObjectMapper(), http, clock);
    }

    private HttpResponse<?> response(int first, int last) {
        String body = IntStream.rangeClosed(first, last)
                .mapToLong(offset -> MINUTE.plusSeconds(offset * 60L).toEpochMilli())
                .mapToObj(open -> "[" + open + ",100,100,100,100,1," + (open + 59_999) + ",100,1,1,100]")
                .collect(Collectors.joining(",", "[", "]"));
        HttpResponse<String> response = mock();
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(body);
        return response;
    }
}
