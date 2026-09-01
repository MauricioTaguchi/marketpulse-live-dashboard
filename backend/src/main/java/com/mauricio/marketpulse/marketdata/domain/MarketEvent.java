package com.mauricio.marketpulse.marketdata.domain;

import java.time.Instant;

public interface MarketEvent {

    int SCHEMA_VERSION = 1;

    default int schemaVersion() {
        return SCHEMA_VERSION;
    }

    String provider();

    String symbol();

    String streamType();

    long sourceSequence();

    Instant sourceEventTime();

    Instant receivedAt();
}
