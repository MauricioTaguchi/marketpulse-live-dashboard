INSERT INTO instrument (exchange, symbol, base_asset, quote_asset, enabled)
VALUES
    ('BINANCE', 'BTCUSDT', 'BTC', 'USDT', TRUE),
    ('BINANCE', 'ETHUSDT', 'ETH', 'USDT', TRUE),
    ('BINANCE', 'SOLUSDT', 'SOL', 'USDT', TRUE)
ON CONFLICT (exchange, symbol) DO UPDATE
SET base_asset = EXCLUDED.base_asset,
    quote_asset = EXCLUDED.quote_asset,
    enabled = EXCLUDED.enabled;
