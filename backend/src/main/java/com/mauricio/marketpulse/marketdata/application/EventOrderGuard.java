package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.MarketEvent;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Atomically keeps the latest upstream cursor for each provider/symbol/stream.
 *
 * <p>Candle updates are ordered within their opening minute. A new minute
 * may start without any trades, and a final update may reuse a trade ID.
 * Other streams use source sequence and event time.</p>
 */
@Component
public final class EventOrderGuard {

    private final ConcurrentMap<StreamKey, Cursor> cursors = new ConcurrentHashMap<>();

    /**
     * Accepts the first event of a stream and every event newer than its cursor.
     * Exact duplicates and out-of-order events are rejected.
     */
    public boolean accept(MarketEvent event) {
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(event.sourceEventTime(), "event.sourceEventTime");

        StreamKey key = new StreamKey(event.provider(), event.symbol(), event.streamType());
        Cursor candidate = Cursor.from(event);
        AtomicBoolean accepted = new AtomicBoolean();

        cursors.compute(key, (ignored, current) -> {
            if (current == null || candidate.isAfter(current)) {
                accepted.set(true);
                return candidate;
            }
            return current;
        });

        return accepted.get();
    }

    /** Removes the cursor for one exact provider/symbol/stream key. */
    public boolean reset(String provider, String symbol, String streamType) {
        return cursors.remove(new StreamKey(provider, symbol, streamType)) != null;
    }

    /** Removes every stream cursor associated with a provider and symbol. */
    public int reset(String provider, String symbol) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(symbol, "symbol");

        int before = cursors.size();
        cursors.keySet().removeIf(key -> key.provider().equals(provider) && key.symbol().equals(symbol));
        return before - cursors.size();
    }

    /**
     * Drops inactive cursors whose last accepted source event is before the
     * supplied event-time cutoff. Concurrent updates are removed only when the
     * exact stale cursor is still present.
     */
    public int pruneBefore(Instant eventTimeCutoff) {
        Objects.requireNonNull(eventTimeCutoff, "eventTimeCutoff");
        int removed = 0;
        for (var entry : cursors.entrySet()) {
            Cursor cursor = entry.getValue();
            if (cursor.sourceEventTime().isBefore(eventTimeCutoff)
                    && cursors.remove(entry.getKey(), cursor)) {
                removed++;
            }
        }
        return removed;
    }

    public int trackedStreamCount() {
        return cursors.size();
    }

    public void clear() {
        cursors.clear();
    }

    private record StreamKey(String provider, String symbol, String streamType) {
        private StreamKey {
            Objects.requireNonNull(provider, "provider");
            Objects.requireNonNull(symbol, "symbol");
            Objects.requireNonNull(streamType, "streamType");
        }
    }

    private record Cursor(long sourceSequence, Instant sourceEventTime, Instant candleOpen, boolean closed) {
        private static Cursor from(MarketEvent event) {
            if (event instanceof CandleEvent candle) {
                return new Cursor(candle.sourceSequence(), candle.sourceEventTime(), candle.openTime(), candle.closed());
            }
            return new Cursor(event.sourceSequence(), event.sourceEventTime(), null, false);
        }

        private boolean isAfter(Cursor other) {
            if (candleOpen != null && other.candleOpen != null) {
                int minute = candleOpen.compareTo(other.candleOpen);
                if (minute != 0) {
                    return minute > 0;
                }
                if (closed != other.closed) {
                    return closed;
                }
            }
            int sequenceComparison = Long.compare(sourceSequence, other.sourceSequence);
            return sequenceComparison > 0
                    || (sequenceComparison == 0 && sourceEventTime.isAfter(other.sourceEventTime));
        }
    }
}
