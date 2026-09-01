package com.mauricio.marketpulse.persistence;

import com.mauricio.marketpulse.marketdata.domain.CandleEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

@Repository
public class JdbcCandleRepository implements CandleRepository {

    private static final int MAX_QUERY_LIMIT = 1_000;
    private static final List<String> KNOWN_QUOTE_ASSETS = List.of(
            "FDUSD", "USDT", "USDC", "BUSD", "TUSD", "USDP",
            "DAI", "BRL", "EUR", "GBP", "TRY", "BTC", "ETH", "BNB", "USD"
    );

    private static final String UPSERT_INSTRUMENT_SQL = """
            INSERT INTO instrument (exchange, symbol, base_asset, quote_asset, enabled)
            VALUES (?, ?, ?, ?, TRUE)
            ON CONFLICT (exchange, symbol)
            DO UPDATE SET
                base_asset = EXCLUDED.base_asset,
                quote_asset = EXCLUDED.quote_asset,
                enabled = TRUE
            """;

    private static final String CANDLE_COLUMNS = """
            exchange, symbol, timeframe, open_time, close_time,
            open_price, high_price, low_price, close_price,
            base_volume, quote_volume, taker_buy_quote_volume,
            trade_count, last_trade_id, source_event_time, received_at
            """;

    private static final String UPSERT_CANDLE_SQL = """
            INSERT INTO market_candle (
                exchange, symbol, timeframe, open_time, close_time,
                open_price, high_price, low_price, close_price,
                base_volume, quote_volume, taker_buy_quote_volume,
                trade_count, last_trade_id, source_event_time, received_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (exchange, symbol, timeframe, open_time)
            DO UPDATE SET
                close_time = EXCLUDED.close_time,
                open_price = EXCLUDED.open_price,
                high_price = EXCLUDED.high_price,
                low_price = EXCLUDED.low_price,
                close_price = EXCLUDED.close_price,
                base_volume = EXCLUDED.base_volume,
                quote_volume = EXCLUDED.quote_volume,
                taker_buy_quote_volume = EXCLUDED.taker_buy_quote_volume,
                trade_count = EXCLUDED.trade_count,
                last_trade_id = EXCLUDED.last_trade_id,
                source_event_time = EXCLUDED.source_event_time,
                received_at = EXCLUDED.received_at
            WHERE EXCLUDED.source_event_time > market_candle.source_event_time
            """;

    private static final String UPSERT_CHECKPOINT_SQL = """
            INSERT INTO ingestion_checkpoint (
                source, stream_key, symbol, last_source_id,
                last_event_time, last_closed_open_time, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
            ON CONFLICT (source, stream_key, symbol)
            DO UPDATE SET
                last_source_id = EXCLUDED.last_source_id,
                last_event_time = EXCLUDED.last_event_time,
                last_closed_open_time = EXCLUDED.last_closed_open_time,
                updated_at = CURRENT_TIMESTAMP
            WHERE ingestion_checkpoint.last_event_time IS NULL
               OR EXCLUDED.last_event_time > ingestion_checkpoint.last_event_time
            """;

    private static final RowMapper<CandleEvent> CANDLE_ROW_MAPPER = (resultSet, rowNum) ->
            new CandleEvent(
                    resultSet.getString("exchange"),
                    resultSet.getString("symbol"),
                    resultSet.getString("timeframe"),
                    resultSet.getTimestamp("open_time").toInstant(),
                    resultSet.getTimestamp("close_time").toInstant(),
                    resultSet.getBigDecimal("open_price"),
                    resultSet.getBigDecimal("high_price"),
                    resultSet.getBigDecimal("low_price"),
                    resultSet.getBigDecimal("close_price"),
                    resultSet.getBigDecimal("base_volume"),
                    resultSet.getBigDecimal("quote_volume"),
                    resultSet.getBigDecimal("taker_buy_quote_volume"),
                    resultSet.getLong("trade_count"),
                    resultSet.getLong("last_trade_id"),
                    true,
                    resultSet.getTimestamp("source_event_time").toInstant(),
                    resultSet.getTimestamp("received_at").toInstant()
            );

    private final JdbcTemplate jdbcTemplate;

    public JdbcCandleRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate");
    }

    @Override
    @Transactional
    public void upsertClosedAndCheckpoint(CandleEvent candle) {
        Objects.requireNonNull(candle, "candle");
        if (!candle.closed()) {
            return;
        }

        upsertInstrument(instrumentFor(candle));

        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(UPSERT_CANDLE_SQL);
            bindCandle(statement, candle);
            return statement;
        });

        jdbcTemplate.update(
                UPSERT_CHECKPOINT_SQL,
                normalizeProvider(candle.provider()),
                candle.streamType(),
                normalizeSymbol(candle.symbol()),
                candle.sourceSequence(),
                Timestamp.from(candle.sourceEventTime()),
                Timestamp.from(candle.openTime())
        );
    }

    @Override
    @Transactional
    public int upsertClosedCandles(List<CandleEvent> candles) {
        Objects.requireNonNull(candles, "candles");
        if (candles.isEmpty()) {
            return 0;
        }

        List<CandleEvent> closedCandles = new ArrayList<>(candles.size());
        for (CandleEvent candle : candles) {
            Objects.requireNonNull(candle, "candles must not contain null elements");
            if (candle.closed()) {
                closedCandles.add(candle);
            }
        }
        if (closedCandles.isEmpty()) {
            return 0;
        }

        List<InstrumentKey> instruments = closedCandles.stream()
                .map(JdbcCandleRepository::instrumentFor)
                .distinct()
                .toList();
        jdbcTemplate.batchUpdate(
                UPSERT_INSTRUMENT_SQL,
                instruments,
                instruments.size(),
                JdbcCandleRepository::bindInstrument
        );

        int[][] results = jdbcTemplate.batchUpdate(
                UPSERT_CANDLE_SQL,
                closedCandles,
                closedCandles.size(),
                JdbcCandleRepository::bindCandle
        );

        int affectedRows = 0;
        for (int[] batch : results) {
            for (int result : batch) {
                if (result > 0 || result == Statement.SUCCESS_NO_INFO) {
                    affectedRows++;
                }
            }
        }
        return affectedRows;
    }

    @Override
    public List<CandleEvent> findLatest(String provider, String symbol, String interval, int limit) {
        int effectiveLimit = Math.min(Math.max(limit, 1), MAX_QUERY_LIMIT);

        String sql = """
                SELECT %s
                FROM (
                    SELECT %s
                    FROM market_candle
                    WHERE exchange = ? AND symbol = ? AND timeframe = ?
                    ORDER BY open_time DESC
                    LIMIT ?
                ) latest
                ORDER BY open_time ASC
                """.formatted(CANDLE_COLUMNS, CANDLE_COLUMNS);

        return jdbcTemplate.query(
                sql,
                CANDLE_ROW_MAPPER,
                normalizeProvider(provider),
                normalizeSymbol(symbol),
                normalizeInterval(interval),
                effectiveLimit
        );
    }

    @Override
    public Optional<Instant> findLastClosedOpenTime(
            String provider,
            String symbol,
            String interval
    ) {
        String sql = """
                SELECT MAX(last_closed_open_time)
                FROM ingestion_checkpoint
                WHERE source = ? AND symbol = ? AND stream_key = ?
                """;

        Timestamp result = jdbcTemplate.queryForObject(
                sql,
                Timestamp.class,
                normalizeProvider(provider),
                normalizeSymbol(symbol),
                "kline_" + normalizeInterval(interval)
        );
        return Optional.ofNullable(result).map(Timestamp::toInstant);
    }

    private void upsertInstrument(InstrumentKey instrument) {
        jdbcTemplate.update(
                UPSERT_INSTRUMENT_SQL,
                instrument.provider(),
                instrument.symbol(),
                instrument.baseAsset(),
                instrument.quoteAsset()
        );
    }

    private static void bindInstrument(
            PreparedStatement statement,
            InstrumentKey instrument
    ) throws SQLException {
        statement.setString(1, instrument.provider());
        statement.setString(2, instrument.symbol());
        statement.setString(3, instrument.baseAsset());
        statement.setString(4, instrument.quoteAsset());
    }

    private static void bindCandle(PreparedStatement statement, CandleEvent candle) throws SQLException {
        statement.setString(1, normalizeProvider(candle.provider()));
        statement.setString(2, normalizeSymbol(candle.symbol()));
        statement.setString(3, normalizeInterval(candle.interval()));
        statement.setTimestamp(4, Timestamp.from(candle.openTime()));
        statement.setTimestamp(5, Timestamp.from(candle.closeTime()));
        statement.setBigDecimal(6, candle.openPrice());
        statement.setBigDecimal(7, candle.highPrice());
        statement.setBigDecimal(8, candle.lowPrice());
        statement.setBigDecimal(9, candle.closePrice());
        statement.setBigDecimal(10, candle.baseVolume());
        statement.setBigDecimal(11, candle.quoteVolume());
        if (candle.takerBuyQuoteVolume() == null) {
            statement.setNull(12, Types.NUMERIC);
        } else {
            statement.setBigDecimal(12, candle.takerBuyQuoteVolume());
        }
        statement.setLong(13, candle.tradeCount());
        statement.setLong(14, candle.lastTradeId());
        statement.setTimestamp(15, Timestamp.from(candle.sourceEventTime()));
        statement.setTimestamp(16, Timestamp.from(candle.receivedAt()));
    }

    private static String normalizeProvider(String provider) {
        Objects.requireNonNull(provider, "provider");
        return provider.toUpperCase(Locale.ROOT);
    }

    private static String normalizeSymbol(String symbol) {
        Objects.requireNonNull(symbol, "symbol");
        return symbol.toUpperCase(Locale.ROOT);
    }

    private static String normalizeInterval(String interval) {
        Objects.requireNonNull(interval, "interval");
        return interval.toLowerCase(Locale.ROOT);
    }

    private static InstrumentKey instrumentFor(CandleEvent candle) {
        String provider = normalizeProvider(candle.provider());
        String symbol = normalizeSymbol(candle.symbol());
        String quoteAsset = KNOWN_QUOTE_ASSETS.stream()
                .filter(candidate -> symbol.length() > candidate.length())
                .filter(symbol::endsWith)
                .findFirst()
                .orElse("UNRESOLVED");
        String baseAsset = "UNRESOLVED".equals(quoteAsset)
                ? symbol
                : symbol.substring(0, symbol.length() - quoteAsset.length());
        return new InstrumentKey(provider, symbol, baseAsset, quoteAsset);
    }

    private record InstrumentKey(
            String provider,
            String symbol,
            String baseAsset,
            String quoteAsset
    ) {
    }
}
