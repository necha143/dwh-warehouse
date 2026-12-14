-- Витрина 1: оборот товаров. Зерно: день x склад x товар.
CREATE TABLE IF NOT EXISTS mart.turnover_daily
(
    movement_date    Date,
    warehouse_id     UUID,
    product_id       UUID,
    received_qty     Decimal(18, 3),
    shipped_qty      Decimal(18, 3),
    transfer_in_qty  Decimal(18, 3),
    transfer_out_qty Decimal(18, 3),
    received_amount  Decimal(18, 4),
    shipped_amount   Decimal(18, 4),
    turnover_amount  Decimal(18, 4),
    avg_price        Decimal(14, 4),
    ops_count        UInt32,
    _version         UInt64
) ENGINE = ReplacingMergeTree(_version)
PARTITION BY toYYYYMM(movement_date)
ORDER BY (movement_date, warehouse_id, product_id);

-- Витрина 2: складские остатки. Зерно: день x склад x товар (плотный календарь:
-- строка есть и в дни без движений, от первого движения до последней даты в DWH).
CREATE TABLE IF NOT EXISTS mart.stock_daily
(
    stock_date        Date,
    warehouse_id      UUID,
    product_id        UUID,
    opening_qty       Decimal(18, 3),
    in_qty            Decimal(18, 3),
    out_qty           Decimal(18, 3),
    closing_qty       Decimal(18, 3),
    avg_daily_out_30d Float64,
    days_of_cover     Float64,
    is_deficit        UInt8,
    _version          UInt64
) ENGINE = ReplacingMergeTree(_version)
PARTITION BY toYYYYMM(stock_date)
ORDER BY (stock_date, warehouse_id, product_id);


-- Витрина оборота с названиями склада и товара
CREATE VIEW IF NOT EXISTS mart.v_turnover AS
SELECT t.*, w.name AS warehouse_name, p.name AS product_name, p.category_name AS category_name
FROM mart.turnover_daily AS t FINAL
LEFT JOIN (SELECT warehouse_id AS w_id, name FROM dwh.dim_warehouse FINAL) AS w
ON t.warehouse_id = w.w_id
    LEFT JOIN (SELECT product_id AS p_id, name, category_name FROM dwh.v_product_current) AS p ON t.product_id = p.p_id;

-- Витрина остатков с названиями склада и товара
CREATE VIEW IF NOT EXISTS mart.v_stock AS
SELECT s.*, w.name AS warehouse_name, p.name AS product_name
FROM mart.stock_daily AS s FINAL
LEFT JOIN (SELECT warehouse_id AS w_id, name FROM dwh.dim_warehouse FINAL) AS w
ON s.warehouse_id = w.w_id
    LEFT JOIN (SELECT product_id AS p_id, name FROM dwh.v_product_current) AS p ON s.product_id = p.p_id;

-- Остатки на последнюю дату (текущее состояние складов)
CREATE VIEW IF NOT EXISTS mart.v_stock_current AS
SELECT *
FROM mart.v_stock
WHERE stock_date = (SELECT max(stock_date) FROM mart.stock_daily)
