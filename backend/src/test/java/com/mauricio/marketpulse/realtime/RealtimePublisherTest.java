package com.mauricio.marketpulse.realtime;

import com.mauricio.marketpulse.marketdata.domain.ForecastDataQuality;
import com.mauricio.marketpulse.marketdata.domain.ForecastSnapshot;
import com.mauricio.marketpulse.marketdata.domain.ForecastStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class RealtimePublisherTest {

    @Test
    void publishesAggregateForecastWithOneMonotonicTopicVersion() {
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        RealtimePublisher publisher = new RealtimePublisher(messagingTemplate);
        ForecastSnapshot forecast = disabledForecast();

        publisher.publishForecast(forecast);
        publisher.publishForecast(forecast);

        ArgumentCaptor<Object> envelopeCaptor = ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate, times(2)).convertAndSend(
                org.mockito.ArgumentMatchers.eq("/topic/market/BTCUSDT/forecast"),
                envelopeCaptor.capture()
        );
        List<Object> values = envelopeCaptor.getAllValues();
        MessageEnvelope<?> first = (MessageEnvelope<?>) values.get(0);
        MessageEnvelope<?> second = (MessageEnvelope<?>) values.get(1);
        assertEquals("FORECAST", first.type());
        assertEquals("BTCUSDT", first.symbol());
        assertEquals(1L, first.version());
        assertEquals(2L, second.version());
        assertEquals(forecast, second.data());
    }

    private static ForecastSnapshot disabledForecast() {
        return new ForecastSnapshot(
                ForecastSnapshot.SCHEMA_VERSION,
                "DEMO",
                "BTCUSDT",
                ForecastSnapshot.INTERVAL,
                null,
                null,
                ForecastStatus.DISABLED,
                List.of(),
                new ForecastDataQuality(0, 0, BigDecimal.ZERO, 0),
                Instant.parse("2026-09-01T18:00:00Z"),
                Instant.parse("2026-09-01T18:00:00Z"),
                "Forecasting is disabled by configuration.",
                ForecastSnapshot.DISCLAIMER
        );
    }
}
