package com.mauricio.marketpulse.persistence;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class JdbcCandleRepositoryTest {

    private static final Instant OPEN_TIME = Instant.parse("2026-08-31T12:00:00Z");

    @Mock
    private JdbcTemplate jdbcTemplate;

    private JdbcCandleRepository repository;

    @BeforeEach
    void setUp() {
        repository = new JdbcCandleRepository(jdbcTemplate);
    }

    @Test
    void createsDemoInstrumentBeforePersistingCandleAndCheckpoint() {
        repository.upsertClosedAndCheckpoint(candle("DEMO", "DOGEUSDT"));

        InOrder ordered = inOrder(jdbcTemplate);
        ordered.verify(jdbcTemplate).update(
                argThat(sql -> sql.contains("INSERT INTO instrument")),
                eq("DEMO"),
                eq("DOGEUSDT"),
                eq("DOGE"),
                eq("USDT")
        );
        ordered.verify(jdbcTemplate).update(any(PreparedStatementCreator.class));
        ordered.verify(jdbcTemplate).update(
                argThat(sql -> sql.contains("INSERT INTO ingestion_checkpoint")),
                eq("DEMO"),
                eq("kline_1m"),
                eq("DOGEUSDT"),
                eq(42L),
                eq(Timestamp.from(OPEN_TIME.plusSeconds(60))),
                eq(Timestamp.from(OPEN_TIME))
        );
    }

    @Test
    void filtersCandleHistoryByProvider() {
        repository.findLatest("demo", "btcusdt", "1M", 25);

        verify(jdbcTemplate).query(
                argThat(sql -> sql.contains(
                        "WHERE exchange = ? AND symbol = ? AND timeframe = ?")),
                any(RowMapper.class),
                eq("DEMO"),
                eq("BTCUSDT"),
                eq("1m"),
                eq(25)
        );
    }

    @Test
    void filtersCheckpointByProvider() {
        assertTrue(repository.findLastClosedOpenTime("demo", "btcusdt", "1M").isEmpty());

        verify(jdbcTemplate).queryForObject(
                argThat(sql -> sql.contains(
                        "WHERE source = ? AND symbol = ? AND stream_key = ?")),
                eq(Timestamp.class),
                eq("DEMO"),
                eq("BTCUSDT"),
                eq("kline_1m")
        );
    }

    private static CandleEvent candle(String provider, String symbol) {
        return new CandleEvent(
                provider,
                symbol,
                "1m",
                OPEN_TIME,
                OPEN_TIME.plusSeconds(60).minusMillis(1),
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(101),
                BigDecimal.valueOf(99),
                BigDecimal.valueOf(100),
                BigDecimal.ONE,
                BigDecimal.valueOf(100),
                null,
                1,
                42,
                true,
                OPEN_TIME.plusSeconds(60),
                OPEN_TIME.plusSeconds(60).plusMillis(1)
        );
    }
}
