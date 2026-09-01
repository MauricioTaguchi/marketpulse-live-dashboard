package com.mauricio.marketpulse.marketdata.infrastructure.binance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import com.mauricio.marketpulse.marketdata.domain.TickerEvent;
import com.mauricio.marketpulse.marketdata.domain.TradeEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BinanceMessageMapperTest {

    private BinanceMessageMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new BinanceMessageMapper(new ObjectMapper());
    }

    @Test
    void mapsCombinedTradePayloadWithoutLosingDecimalPrecision() {
        String json = """
                {
                  "stream": "btcusdt@trade",
                  "data": {
                    "e": "trade", "E": 1725105600123, "s": "BTCUSDT",
                    "t": 987654321, "p": "68000.12345678", "q": "0.00125000",
                    "T": 1725105600120, "m": false
                  }
                }
                """;

        TradeEvent event = assertInstanceOf(TradeEvent.class, mapper.map(json).orElseThrow());

        assertEquals("BTCUSDT", event.symbol());
        assertEquals(987654321L, event.tradeId());
        assertEquals(new BigDecimal("68000.12345678"), event.price());
        assertEquals(new BigDecimal("0.00125000"), event.quantity());
        assertFalse(event.buyerMaker());
        assertEquals(Instant.ofEpochMilli(1725105600123L), event.sourceEventTime());
    }

    @Test
    void mapsTickerPayload() {
        String json = """
                {"stream":"ethusdt@ticker","data":{
                  "e":"24hrTicker","E":1725105601000,"s":"ETHUSDT",
                  "p":"100.00","P":"2.50","o":"4000.00","c":"4100.00",
                  "b":"4099.50","a":"4100.50","h":"4200.00","l":"3900.00",
                  "v":"10000.5","q":"40500000.25"
                }}
                """;

        TickerEvent event = assertInstanceOf(TickerEvent.class, mapper.map(json).orElseThrow());

        assertEquals(new BigDecimal("4100.00"), event.lastPrice());
        assertEquals(new BigDecimal("4099.50"), event.bidPrice());
        assertEquals(new BigDecimal("4100.50"), event.askPrice());
        assertEquals(new BigDecimal("2.50"), event.priceChangePercent());
        assertEquals(new BigDecimal("40500000.25"), event.quoteVolume24h());
    }

    @Test
    void mapsClosedKlinePayload() {
        String json = """
                {"stream":"solusdt@kline_1m","data":{
                  "e":"kline","E":1725105660001,"s":"SOLUSDT","k":{
                    "t":1725105600000,"T":1725105659999,"s":"SOLUSDT","i":"1m",
                    "f":10,"L":19,"o":"160.00","c":"161.00","h":"162.00","l":"159.50",
                    "v":"250.0","n":10,"x":true,"q":"40125.0","V":"100.0","Q":"16050.0"
                  }
                }}
                """;

        CandleEvent event = assertInstanceOf(CandleEvent.class, mapper.map(json).orElseThrow());

        assertTrue(event.closed());
        assertEquals("1m", event.interval());
        assertEquals(19L, event.lastTradeId());
        assertEquals(new BigDecimal("161.00"), event.closePrice());
        assertEquals(Instant.ofEpochMilli(1725105600000L), event.openTime());
    }

    @Test
    void ignoresUnsupportedEventsAndRejectsMalformedRequiredFields() {
        assertTrue(mapper.map("{\"data\":{\"e\":\"depthUpdate\"}}").isEmpty());
        assertThrows(BinanceMessageMapper.BinancePayloadException.class,
                () -> mapper.map("{\"data\":{\"e\":\"trade\",\"s\":\"BTCUSDT\"}}"));
    }
}
