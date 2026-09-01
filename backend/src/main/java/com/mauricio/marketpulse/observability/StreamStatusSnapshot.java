package com.mauricio.marketpulse.observability;

import java.time.Instant;

/**
 * A bounded-window view of one upstream stream.
 */
public record StreamStatusSnapshot(
        String state,
        Instant lastEventAt,
        double freshnessSeconds,
        long receivedEvents,
        double eventsPerSecond
) {
}
