package com.mauricio.marketpulse.observability;

public enum ProviderConnectionState {
    STARTING,
    BOOTSTRAPPING,
    LIVE,
    DEMO,
    RECONNECTING,
    DEGRADED,
    OFFLINE
}
