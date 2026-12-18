package com.mauricio.marketpulse.marketdata.infrastructure.binance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mauricio.marketpulse.marketdata.application.EventOrderGuard;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CandleCursorRecoveryTest {

    @Test
    void missingLastTradeIdDoesNotBlockLaterCandleUpdates() {
        var mapper = new BinanceMessageMapper(new ObjectMapper());
        var guard = new EventOrderGuard();

        assertTrue(guard.accept(mapper.map(kline(1_700_000_040_000L, 100)).orElseThrow()));
        assertThrows(BinanceMessageMapper.BinancePayloadException.class,
                () -> mapper.map(kline(1_700_000_041_000L, null)).ifPresent(guard::accept));

        var next = mapper.map(kline(1_700_000_042_000L, 101)).orElseThrow();
        assertTrue(guard.accept(next), "A missing L must not advance the trade ID cursor past 101");
    }

    @Test
    void anEmptyMinuteAcceptsItsFirstTradeAndCannotReopenAfterTheClose() {
        var mapper = new BinanceMessageMapper(new ObjectMapper());
        var guard = new EventOrderGuard();
        var empty = mapper.map(kline(1_700_000_040_000L, -1)).orElseThrow();
        assertEquals(-1, empty.sourceSequence());
        assertTrue(guard.accept(empty));
        String firstTrade = kline(1_700_000_041_000L, 100);
        assertTrue(guard.accept(mapper.map(firstTrade).orElseThrow()));
        String close = kline(1_700_000_100_000L, 100, true);
        assertTrue(guard.accept(mapper.map(close).orElseThrow()));
        assertFalse(guard.accept(mapper.map(kline(1_700_000_100_001L, 101)).orElseThrow()));
    }

    private static String kline(long eventTime, Integer lastTradeId) {
        return kline(eventTime, lastTradeId, false);
    }

    private static String kline(long eventTime, Integer lastTradeId, boolean closed) {
        String idField = lastTradeId == null ? "" : "\"L\":" + lastTradeId + ",";
        return """
                {"e":"kline","E":%d,"s":"BTCUSDT","k":{
                  "t":1700000040000,"T":1700000099999,"i":"1m",
                  %s"o":"100","h":"110","l":"95","c":"101",
                  "q":"1000","v":"10","n":5,"x":%b
                }}
                """.formatted(eventTime, idField, closed);
    }
}
