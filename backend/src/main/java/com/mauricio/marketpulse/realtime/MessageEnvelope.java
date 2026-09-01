package com.mauricio.marketpulse.realtime;

import java.time.Instant;

public record MessageEnvelope<T>(
        int schemaVersion,
        String type,
        String symbol,
        long version,
        Instant emittedAt,
        T data
) {
}
