package com.mauricio.marketpulse.observability;

import java.time.Instant;
import java.util.Map;

public record SystemStatusSnapshot(
        int schemaVersion,
        String provider,
        ProviderConnectionState state,
        boolean connected,
        boolean redisAvailable,
        Instant lastEventAt,
        Instant startedAt,
        Instant checkedAt,
        double throughput,
        double latencyP95Ms,
        long reconnects24h,
        double candleCoverage1h,
        Map<String, StreamStatusSnapshot> streams
) {
}
