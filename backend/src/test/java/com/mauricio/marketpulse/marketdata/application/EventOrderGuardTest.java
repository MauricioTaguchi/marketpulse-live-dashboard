package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.marketdata.domain.TradeEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventOrderGuardTest {

    private static final Instant BASE_TIME = Instant.parse("2026-08-31T12:00:00Z");

    @Test
    void acceptsNewerCursorAndRejectsDuplicateAndOutOfOrderEvents() {
        EventOrderGuard guard = new EventOrderGuard();

        assertTrue(guard.accept(trade("BINANCE", "BTCUSDT", 10, BASE_TIME)));
        assertFalse(guard.accept(trade("BINANCE", "BTCUSDT", 10, BASE_TIME)));
        assertFalse(guard.accept(trade("BINANCE", "BTCUSDT", 9, BASE_TIME.plusSeconds(1))));
        assertTrue(guard.accept(trade("BINANCE", "BTCUSDT", 11, BASE_TIME.minusSeconds(1))));

        assertEquals(1, guard.trackedStreamCount());
    }

    @Test
    void usesEventTimeAsTieBreakerAndKeepsStreamKeysIndependent() {
        EventOrderGuard guard = new EventOrderGuard();

        assertTrue(guard.accept(trade("BINANCE", "BTCUSDT", 10, BASE_TIME)));
        assertTrue(guard.accept(trade("BINANCE", "BTCUSDT", 10, BASE_TIME.plusMillis(1))));
        assertTrue(guard.accept(trade("BINANCE", "ETHUSDT", 1, BASE_TIME)));
        assertTrue(guard.accept(trade("DEMO", "BTCUSDT", 1, BASE_TIME)));

        assertEquals(3, guard.trackedStreamCount());
    }

    @Test
    void acceptsConcurrentDuplicateExactlyOnce() throws Exception {
        EventOrderGuard guard = new EventOrderGuard();
        TradeEvent duplicate = trade("BINANCE", "BTCUSDT", 42, BASE_TIME);
        ExecutorService executor = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Boolean>> calls = new ArrayList<>();
        for (int index = 0; index < 32; index++) {
            calls.add(() -> {
                start.await();
                return guard.accept(duplicate);
            });
        }

        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (Callable<Boolean> call : calls) {
                results.add(executor.submit(call));
            }
            start.countDown();

            long accepted = 0;
            for (Future<Boolean> result : results) {
                if (result.get()) {
                    accepted++;
                }
            }
            assertEquals(1, accepted);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void prunesCursorsBySourceEventTime() {
        EventOrderGuard guard = new EventOrderGuard();
        guard.accept(trade("BINANCE", "BTCUSDT", 1, BASE_TIME));
        guard.accept(trade("BINANCE", "ETHUSDT", 1, BASE_TIME.plusSeconds(10)));

        assertEquals(1, guard.pruneBefore(BASE_TIME.plusSeconds(5)));
        assertEquals(1, guard.trackedStreamCount());
    }

    private static TradeEvent trade(String provider, String symbol, long id, Instant eventTime) {
        return new TradeEvent(
                provider,
                symbol,
                id,
                BigDecimal.valueOf(100),
                BigDecimal.ONE,
                false,
                eventTime,
                eventTime.plusMillis(1)
        );
    }
}
