-- @task: T1. Агрегация по месяцам (полное сканирование факта)
-- @pg
SELECT date_trunc('month', m.movement_ts)::date                      AS month,
       SUM(CASE WHEN t.code = 'RECEIPT' THEN m.quantity ELSE 0 END)  AS received_qty,
       SUM(CASE WHEN t.code = 'SHIPMENT' THEN m.quantity ELSE 0 END) AS shipped_qty,
       SUM(m.quantity * m.unit_price)                                AS amount
FROM wh.stock_movement m
         JOIN wh.movement_type t ON t.id = m.movement_type_id
WHERE m.quantity > 0
  AND m.unit_price >= 0
  AND m.doc_type IS NOT NULL
  AND m.movement_ts BETWEEN '2000-01-01' AND '2035-12-31'
GROUP BY 1
ORDER BY 1
-- @ch
SELECT toStartOfMonth(movement_date)               AS month,
       sumIf(quantity, movement_type = 'RECEIPT')  AS received_qty,
       sumIf(quantity, movement_type = 'SHIPMENT') AS shipped_qty,
       sum(amount)                                 AS amount
FROM dwh.fact_stock_movement FINAL
GROUP BY month
ORDER BY month

-- @task: T2. Топ-20 товаров по отгрузкам с названиями (агрегация + соединение со справочником)
-- @pg
SELECT m.product_id, p.name, SUM(m.quantity) AS shipped_qty, COUNT(*) AS ops
FROM wh.stock_movement m
         JOIN wh.product p ON p.id = m.product_id
WHERE m.movement_type_id = '00000000-0000-4000-8000-000000000002'
  AND m.quantity > 0
  AND m.unit_price >= 0
  AND m.doc_type IS NOT NULL
  AND m.movement_ts BETWEEN '2000-01-01' AND '2035-12-31'
GROUP BY m.product_id, p.name
ORDER BY shipped_qty DESC, m.product_id
LIMIT 20
-- @ch
SELECT f.product_id, any (p.name) AS name, sum(f.quantity) AS shipped_qty, count() AS ops
FROM dwh.fact_stock_movement AS f FINAL
    INNER JOIN (SELECT product_id, argMax(name, valid_from) AS name FROM dwh.dim_product GROUP BY product_id) AS p
ON f.product_id = p.product_id
WHERE f.movement_type = 'SHIPMENT'
GROUP BY f.product_id
ORDER BY shipped_qty DESC, f.product_id
LIMIT 20

-- @task: T3. Накопительный баланс по дням для склада WH-01 (оконная функция)
-- @pg
SELECT d, net, SUM(net) OVER (ORDER BY d) AS running_balance
FROM (SELECT m.movement_ts::date AS d, SUM(m.quantity * t.direction) AS net
      FROM wh.stock_movement m
               JOIN wh.movement_type t ON t.id = m.movement_type_id
      WHERE m.warehouse_id = (SELECT id FROM wh.warehouse WHERE code = 'WH-01')
        AND m.quantity > 0
        AND m.unit_price >= 0
        AND m.doc_type IS NOT NULL
        AND m.movement_ts BETWEEN '2000-01-01' AND '2035-12-31'
      GROUP BY 1) x
ORDER BY d
-- @ch
SELECT movement_date                                                                           AS d,
       net,
       sum(net) OVER (ORDER BY movement_date ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) AS running_balance
FROM (SELECT movement_date, sum(quantity_signed) AS net
      FROM dwh.fact_stock_movement FINAL
      WHERE warehouse_id = (SELECT warehouse_id FROM dwh.dim_warehouse FINAL WHERE code = 'WH-01')
      GROUP BY movement_date)
ORDER BY d

-- @task: T4. Точечная выборка: движения одного товара за последние 90 дней (индекс PostgreSQL выигрывает или нет)
-- @pg
SELECT m.id AS movement_id, m.movement_ts, m.warehouse_id, m.movement_type_id, m.quantity, m.unit_price
FROM wh.stock_movement m
WHERE m.product_id = (SELECT id FROM wh.product WHERE sku = 'SKU-000100')
  AND m.movement_ts < '2090-01-01'
  AND m.movement_ts >=
      (SELECT MAX(movement_ts) FROM wh.stock_movement WHERE movement_ts < '2090-01-01') - INTERVAL '90 days'
ORDER BY m.movement_ts
-- @ch
SELECT movement_id, movement_ts, warehouse_id, movement_type_id, quantity, unit_price
FROM dwh.fact_stock_movement FINAL
WHERE product_id = (SELECT product_id FROM dwh.dim_product FINAL WHERE sku = 'SKU-000100' LIMIT 1)
  AND movement_date >= (SELECT max(movement_date) FROM dwh.fact_stock_movement) - 90
ORDER BY movement_ts
