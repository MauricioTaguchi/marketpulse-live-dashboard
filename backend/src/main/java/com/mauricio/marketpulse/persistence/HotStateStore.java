package com.mauricio.marketpulse.persistence;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.MarketSnapshot;

import java.util.Optional;

/**
 * Best-effort hot-state cache. Callers must not treat it as a durable source of
 * truth; closed candle history belongs to {@link CandleRepository}.
 */
public interface HotStateStore {

    void putSnapshot(MarketSnapshot snapshot);

    Optional<MarketSnapshot> getSnapshot(String symbol);

    void putCurrentCandle(CandleEvent candle);

    Optional<CandleEvent> getCurrentCandle(String symbol, String interval);

    boolean isRedisAvailable();
}
