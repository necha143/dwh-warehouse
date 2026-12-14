-- Аналитические индексы для честного сравнения PostgreSQL и ClickHouse
CREATE INDEX IF NOT EXISTS ix_sm_ts            ON wh.stock_movement (movement_ts);
CREATE INDEX IF NOT EXISTS ix_sm_product_ts    ON wh.stock_movement (product_id, movement_ts);
CREATE INDEX IF NOT EXISTS ix_sm_warehouse_ts  ON wh.stock_movement (warehouse_id, movement_ts);
ANALYZE wh.stock_movement;
