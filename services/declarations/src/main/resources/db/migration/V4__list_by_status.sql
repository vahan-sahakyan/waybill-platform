-- concurrently: traders can keep lodging while the index is built
SET statement_timeout = 0;
CREATE INDEX CONCURRENTLY IF NOT EXISTS declaration_by_trader_and_status
    ON declaration (trader_id, status, id DESC);
RESET statement_timeout;
