DROP INDEX IF EXISTS wh.ix_sm_ts;
DROP INDEX IF EXISTS wh.ix_sm_product_ts;
DROP INDEX IF EXISTS wh.ix_sm_warehouse_ts;
ANALYZE wh.stock_movement;
