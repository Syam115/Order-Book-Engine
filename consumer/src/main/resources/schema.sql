CREATE TABLE IF NOT EXISTS trades (
    trade_id       VARCHAR(128) PRIMARY KEY,
    symbol         VARCHAR(16)  NOT NULL,
    price          BIGINT       NOT NULL,
    qty            BIGINT       NOT NULL,
    maker_order_id BIGINT       NOT NULL,
    taker_order_id BIGINT       NOT NULL,
    executed_at    TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_trades_symbol_time ON trades (symbol, executed_at DESC);
