package com.mauricio.marketpulse.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mauricio.marketpulse.config.MarketPulseProperties;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.DataStatus;
import com.mauricio.marketpulse.marketdata.domain.MarketSnapshot;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.env.MockEnvironment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisHotStateStoreTest {
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final ValueOperations<String, String> values = mock();

    @Test
    void demoReadsItsOwnNamespaceBeforeTheFirstTickAndKeepsItsOwnHistory() throws Exception {
        Instant minute = Instant.now().truncatedTo(ChronoUnit.MINUTES);
        String liveKey = "md:{BINANCE:BTCUSDT}:candle:1m:current";
        String demoKey = "md:{DEMO:BTCUSDT}:candle:1m:current";
        CandleEvent live = candle("BINANCE", minute, false);
        when(values.get(liveKey)).thenReturn(mapper.writeValueAsString(live));
        RedisHotStateStore store = store("demo");

        assertTrue(store.getCurrentCandle("BTCUSDT", "1m").isEmpty());
        verify(values).get(demoKey);
        verify(values, never()).get(liveKey);

        CandleEvent history = candle("DEMO", minute.minusSeconds(60), true);
        store.putCurrentCandle(history);
        assertThrows(IllegalArgumentException.class, () -> store.putCurrentCandle(live));
        assertEquals(history, store.getCurrentCandle("BTCUSDT", "1m").orElseThrow());
    }

    @Test
    void liveModeIgnoresMislabeledCachedPayloadsAndAcceptsTheNextMatchingSnapshot() throws Exception {
        String key = "md:{BINANCE:BTCUSDT}:snapshot";
        MarketSnapshot live = snapshot("BINANCE", "BTCUSDT");
        MarketSnapshot demo = snapshot("DEMO", "BTCUSDT");
        when(values.get(key)).thenReturn(mapper.writeValueAsString(demo),
                mapper.writeValueAsString(snapshot("BINANCE", "ETHUSDT")), mapper.writeValueAsString(live));
        RedisHotStateStore store = store("live");

        assertTrue(store.getSnapshot("BTCUSDT").isEmpty());
        assertTrue(store.getSnapshot("BTCUSDT").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> store.putSnapshot(demo));
        assertEquals(live, store.getSnapshot("BTCUSDT").orElseThrow());
    }

    private RedisHotStateStore store(String profile) {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenReturn(values);
        var environment = new MockEnvironment();
        environment.setActiveProfiles(profile);
        return new RedisHotStateStore(redis, mapper, new MarketPulseProperties(), environment);
    }

    private static CandleEvent candle(String provider, Instant open, boolean closed) {
        Instant now = Instant.now();
        BigDecimal one = BigDecimal.ONE;
        return new CandleEvent(provider, "BTCUSDT", "1m", open, open.plusMillis(59_999),
                one, one, one, one, one, one, one, 1, 1, closed, now, now);
    }

    private static MarketSnapshot snapshot(String provider, String symbol) {
        Instant now = Instant.now();
        BigDecimal one = BigDecimal.ONE;
        return new MarketSnapshot(1, provider, symbol, 1, one, one, one, one, BigDecimal.ZERO,
                BigDecimal.ZERO, one, one, one, one, now, now, DataStatus.LIVE);
    }
}
