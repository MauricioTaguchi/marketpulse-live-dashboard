CREATE TABLE instrument (
    exchange VARCHAR(32) NOT NULL,
    symbol VARCHAR(32) NOT NULL,
    base_asset VARCHAR(32) NOT NULL,
    quote_asset VARCHAR(32) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT pk_instrument PRIMARY KEY (exchange, symbol),
    CONSTRAINT ck_instrument_exchange_not_blank CHECK (btrim(exchange) <> ''),
    CONSTRAINT ck_instrument_symbol_not_blank CHECK (btrim(symbol) <> ''),
    CONSTRAINT ck_instrument_base_asset_not_blank CHECK (btrim(base_asset) <> ''),
    CONSTRAINT ck_instrument_quote_asset_not_blank CHECK (btrim(quote_asset) <> ''),
    CONSTRAINT ck_instrument_distinct_assets CHECK (base_asset <> quote_asset)
);

CREATE TABLE market_candle (
    exchange VARCHAR(32) NOT NULL,
    symbol VARCHAR(32) NOT NULL,
    timeframe VARCHAR(16) NOT NULL,
    open_time TIMESTAMP WITH TIME ZONE NOT NULL,
    close_time TIMESTAMP WITH TIME ZONE NOT NULL,
    open_price NUMERIC(38, 18) NOT NULL,
    high_price NUMERIC(38, 18) NOT NULL,
    low_price NUMERIC(38, 18) NOT NULL,
    close_price NUMERIC(38, 18) NOT NULL,
    base_volume NUMERIC(38, 18) NOT NULL,
    quote_volume NUMERIC(38, 18) NOT NULL,
    taker_buy_quote_volume NUMERIC(38, 18),
    trade_count BIGINT NOT NULL,
    last_trade_id BIGINT NOT NULL,
    source_event_time TIMESTAMP WITH TIME ZONE NOT NULL,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_market_candle PRIMARY KEY (exchange, symbol, timeframe, open_time),
    CONSTRAINT fk_market_candle_instrument
        FOREIGN KEY (exchange, symbol)
        REFERENCES instrument (exchange, symbol),
    CONSTRAINT ck_market_candle_timeframe_not_blank CHECK (btrim(timeframe) <> ''),
    CONSTRAINT ck_market_candle_time_range CHECK (close_time > open_time),
    CONSTRAINT ck_market_candle_prices_positive CHECK (
        open_price > 0
        AND high_price > 0
        AND low_price > 0
        AND close_price > 0
    ),
    CONSTRAINT ck_market_candle_price_bounds CHECK (
        high_price >= GREATEST(open_price, low_price, close_price)
        AND low_price <= LEAST(open_price, high_price, close_price)
    ),
    CONSTRAINT ck_market_candle_volumes_non_negative CHECK (
        base_volume >= 0
        AND quote_volume >= 0
        AND (
            taker_buy_quote_volume IS NULL
            OR (
                taker_buy_quote_volume >= 0
                AND taker_buy_quote_volume <= quote_volume
            )
        )
    ),
    CONSTRAINT ck_market_candle_trade_count_non_negative CHECK (trade_count >= 0),
    CONSTRAINT ck_market_candle_last_trade_id CHECK (last_trade_id >= -1)
);

CREATE INDEX idx_market_candle_symbol_timeframe_open_time
    ON market_candle (symbol, timeframe, open_time DESC);

CREATE TABLE ingestion_checkpoint (
    source VARCHAR(32) NOT NULL,
    stream_key VARCHAR(128) NOT NULL,
    symbol VARCHAR(32) NOT NULL,
    last_source_id BIGINT,
    last_event_time TIMESTAMP WITH TIME ZONE,
    last_closed_open_time TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_ingestion_checkpoint PRIMARY KEY (source, stream_key, symbol),
    CONSTRAINT ck_ingestion_checkpoint_source_not_blank CHECK (btrim(source) <> ''),
    CONSTRAINT ck_ingestion_checkpoint_stream_key_not_blank CHECK (btrim(stream_key) <> ''),
    CONSTRAINT ck_ingestion_checkpoint_symbol_not_blank CHECK (btrim(symbol) <> ''),
    CONSTRAINT ck_ingestion_checkpoint_last_source_id CHECK (
        last_source_id IS NULL OR last_source_id >= -1
    )
);
