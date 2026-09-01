package com.mauricio.marketpulse.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class StompSubscriptionGuardTest {

    private StompSubscriptionGuard guard;
    private MessageChannel channel;

    @BeforeEach
    void setUp() {
        MarketPulseProperties properties = new MarketPulseProperties();
        properties.setSymbols(List.of("BTCUSDT"));
        guard = new StompSubscriptionGuard(properties);
        channel = mock(MessageChannel.class);
    }

    @Test
    void allowsForecastSubscriptionForConfiguredMarket() {
        Message<byte[]> message = subscribe("/topic/market/BTCUSDT/forecast");

        assertDoesNotThrow(() -> guard.preSend(message, channel));
    }

    @Test
    void rejectsForecastSubscriptionForUnknownMarket() {
        Message<byte[]> message = subscribe("/topic/market/ETHUSDT/forecast");

        assertThrows(IllegalArgumentException.class, () -> guard.preSend(message, channel));
    }

    private static Message<byte[]> subscribe(String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        accessor.setSubscriptionId("forecast-test");
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
