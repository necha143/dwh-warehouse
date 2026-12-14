-- Витрина остатков (день x склад x товар) по одному складу ${warehouse_id}.
-- Строка есть на КАЖДЫЙ день от первого движения пары до последней даты в DWH, даже без движений.
INSERT INTO mart.stock_daily
(stock_date, warehouse_id, product_id, opening_qty, in_qty, out_qty, closing_qty,
 avg_daily_out_30d, days_of_cover, is_deficit, _version)
WITH
    -- 1. пары (склад, товар), которые пересчитываем, и дата первого движения каждой
    pairs AS
        (SELECT warehouse_id, product_id, min(movement_date) AS first_date
         FROM dwh.fact_stock_movement FINAL
         WHERE warehouse_id = ${warehouse_id}
           AND ${product_filter}
         GROUP BY warehouse_id, product_id),
    -- 2. приход и расход по дням
    daily AS
        (SELECT warehouse_id,
                product_id,
                movement_date                   AS stock_date,
                sumIf(quantity, direction = 1)  AS in_qty,
                sumIf(quantity, direction = -1) AS out_qty
         FROM dwh.fact_stock_movement FINAL
         WHERE warehouse_id = ${warehouse_id}
           AND ${product_filter}
         GROUP BY warehouse_id, product_id, stock_date),
    -- 3. плотная сетка: каждая пара x каждый день календаря
    grid AS
        (SELECT p.warehouse_id AS warehouse_id, p.product_id AS product_id, c.date AS stock_date
         FROM pairs AS p
                  CROSS JOIN dwh.dim_date AS c
         WHERE c.date >= p.first_date
           AND c.date <= (SELECT max(movement_date) FROM dwh.fact_stock_movement)),
    -- 4. остаток на конец дня = накопительная сумма (приход − расход); средний расход за 30 дней
    balance AS
        (SELECT g.stock_date                           AS stock_date,
                g.warehouse_id                         AS warehouse_id,
                g.product_id                           AS product_id,
                d.in_qty                               AS in_qty,
                d.out_qty                              AS out_qty,
                sum(d.in_qty - d.out_qty) OVER running AS closing_qty,
                avg(toFloat64(d.out_qty)) OVER last_30 AS avg_out_30d
         FROM grid AS g
                  LEFT JOIN daily AS d
                            ON g.warehouse_id = d.warehouse_id AND g.product_id = d.product_id AND
                               g.stock_date = d.stock_date
         WINDOW running AS (PARTITION BY g.warehouse_id, g.product_id ORDER BY g.stock_date
                 ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW),
                last_30 AS (PARTITION BY g.warehouse_id, g.product_id ORDER BY g.stock_date
                        ROWS BETWEEN 29 PRECEDING AND CURRENT ROW))
SELECT stock_date,
       warehouse_id,
       product_id,
       closing_qty - in_qty + out_qty                                  AS opening_qty,
       in_qty,
       out_qty,
       closing_qty,
       avg_out_30d,
       if(avg_out_30d > 0, toFloat64(closing_qty) / avg_out_30d, 9999) AS cover,
       toUInt8(closing_qty <= 0 OR cover < ${deficit_days})            AS deficit,
       ${version}
FROM balance