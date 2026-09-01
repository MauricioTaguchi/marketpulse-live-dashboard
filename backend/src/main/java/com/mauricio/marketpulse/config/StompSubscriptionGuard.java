package com.mauricio.marketpulse.config;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

@Component
public class StompSubscriptionGuard implements ChannelInterceptor {

    private static final Set<String> MARKET_SUFFIXES = Set.of(
            "snapshot", "candle", "trades", "kpis", "forecast");
    private final Set<String> allowedSymbols;

    public StompSubscriptionGuard(MarketPulseProperties properties) {
        this.allowedSymbols = properties.getSymbols().stream().map(String::toUpperCase).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
        if (accessor.getCommand() == StompCommand.SEND) {
            throw new IllegalArgumentException("Client SEND frames are not supported");
        }
        if (accessor.getCommand() == StompCommand.SUBSCRIBE && !isAllowed(accessor.getDestination())) {
            throw new IllegalArgumentException("Subscription destination is not allowed");
        }
        return message;
    }

    private boolean isAllowed(String destination) {
        if ("/topic/system/status".equals(destination)) {
            return true;
        }
        if (destination == null) {
            return false;
        }
        String[] parts = destination.split("/");
        return parts.length == 5
                && "topic".equals(parts[1])
                && "market".equals(parts[2])
                && allowedSymbols.contains(parts[3].toUpperCase())
                && MARKET_SUFFIXES.contains(parts[4]);
    }
}
