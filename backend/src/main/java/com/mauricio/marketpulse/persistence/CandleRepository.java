package com.mauricio.marketpulse.persistence;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Durable store for closed market candles. PostgreSQL is the source of truth;
 * implementations must therefore make repeated and out-of-order writes safe.
 */
public interface CandleRepository {

    /**
     * Persists a closed candle and advances its ingestion checkpoint atomically.
     */
    void upsertClosedAndCheckpoint(CandleEvent candle);

    /**
     * Persists a batch of closed candles without moving ingestion checkpoints.
     *
     * @return the number of rows inserted or updated
     */
    int upsertClosedCandles(List<CandleEvent> candles);

    /**
     * Returns at most {@code limit} most recent candles, ordered oldest first.
     */
    List<CandleEvent> findLatest(String provider, String symbol, String interval, int limit);

    /**
     * Returns the checkpoint for one provider stream. Provider is part of the
     * lookup so demo and live ingestion can never advance one another's cursor.
     */
    Optional<Instant> findLastClosedOpenTime(String provider, String symbol, String interval);
}
