-- @name: 1. Наиболее активно движущиеся товары за последние 90 дней
SELECT
    any
    (product_name)
    AS product,
    count()                  AS ops,
    sum(quantity)            AS total_qty,
    round(sum(amount), 2)    AS total_amount
FROM dwh.v_movement
WHERE movement_date > (SELECT max(movement_date) FROM dwh.fact_stock_movement) - 90
GROUP BY product_id
ORDER BY ops DESC, product
LIMIT 20;

-- @name: 2a. Товары без единого движения (LEFT ANTI JOIN)
SELECT p.sku, p.name, p.category_name
FROM dwh.v_product_current AS p
    LEFT ANTI JOIN (SELECT DISTINCT product_id FROM dwh.fact_stock_movement) AS m
ON p.product_id = m.product_id
ORDER BY p.sku
LIMIT 50;

-- @name: 2b. Товары с минимальным ненулевым оборотом
SELECT
    any
    (product_name)
    AS product,
    round(sum(turnover_amount), 2)  AS turnover,
    sum(ops_count)                  AS ops
FROM mart.v_turnover
GROUP BY product_id
HAVING turnover > 0
ORDER BY turnover, product
LIMIT 15;

-- @name: 3. Поступления и отгрузки по месяцам + прирост отгрузок к прошлому месяцу (окно)
WITH monthly AS
         (SELECT toStartOfMonth(movement_date)                          AS month,
                 toFloat64(sumIf(quantity, movement_type = 'RECEIPT'))  AS received,
                 toFloat64(sumIf(quantity, movement_type = 'SHIPMENT')) AS shipped
          FROM dwh.v_movement
          GROUP BY month)
SELECT month,
       received,
       shipped,
       lagInFrame(shipped) OVER (ORDER BY month)                                           AS prev_shipped,
       if(prev_shipped > 0, round(100 * (shipped - prev_shipped) / prev_shipped, 1), NULL) AS growth_pct
FROM monthly
ORDER BY month;

-- @name: 4a. Сезонность: среднесуточные отгрузки по месяцам года
WITH daily AS
         (SELECT movement_date, toFloat64(sumIf(quantity, movement_type = 'SHIPMENT')) AS shipped
          FROM dwh.v_movement
          GROUP BY movement_date)
SELECT c.month_name AS month, round(avg(d.shipped), 1) AS avg_daily_shipped
FROM daily AS d
         JOIN dwh.dim_date AS c ON d.movement_date = c.date
GROUP BY c.month, c.month_name
ORDER BY c.month;

-- @name: 4b. Сезонность: среднесуточные отгрузки по дням недели
WITH daily AS
         (SELECT movement_date, toFloat64(sumIf(quantity, movement_type = 'SHIPMENT')) AS shipped
          FROM dwh.v_movement
          GROUP BY movement_date)
SELECT c.day_name AS weekday, round(avg(d.shipped), 1) AS avg_daily_shipped
FROM daily AS d
         JOIN dwh.dim_date AS c ON d.movement_date = c.date
GROUP BY c.day_of_week, c.day_name
ORDER BY c.day_of_week;

-- @name: 5. Средний и медианный объём операции по типам движений и складам
SELECT movement_type,
       warehouse_name,
       count()                 AS ops,
       round(avg(quantity), 2) AS avg_qty,
       quantile(0.5)(quantity) AS median_qty,
       round(avg(amount), 2)   AS avg_amount
FROM dwh.v_movement
GROUP BY movement_type, warehouse_name
ORDER BY movement_type, warehouse_name;

-- @name: 6. Работа поставщиков: объём поставок и доля в общем объёме (окно)
SELECT supplier_name,
       uniqExact(doc_id)                      AS receipts,
       uniqExact(product_id)                  AS products,
       toFloat64(sum(quantity))               AS qty,
       round(sum(amount), 2)                  AS amount,
       round(100 * qty / sum(qty) OVER (), 2) AS share_pct
FROM dwh.v_movement
WHERE movement_type = 'RECEIPT'
GROUP BY supplier_id, supplier_name
ORDER BY qty DESC
LIMIT 15;

-- @name: 7. Текущие остатки по складам
SELECT warehouse_name,
       count()                  AS items,
       sum(closing_qty)         AS total_qty,
       countIf(closing_qty = 0) AS zero_items,
       countIf(is_deficit = 1)  AS deficit_items
FROM mart.v_stock_current
GROUP BY warehouse_name
ORDER BY warehouse_name;

-- @name: 8. Исторические остатки: состояние складов за 180 дней до последней даты
SELECT warehouse_name, count() AS items, sum(closing_qty) AS total_qty
FROM mart.v_stock
WHERE stock_date = (SELECT max(stock_date) FROM mart.stock_daily) - 180
GROUP BY warehouse_name
ORDER BY warehouse_name;

-- @name: 9. Потенциальный дефицит: остатка хватит меньше чем на N дней
SELECT warehouse_name,
       product_name,
       closing_qty,
       round(avg_daily_out_30d, 2) AS avg_daily_out,
       round(days_of_cover, 1)     AS cover_days
FROM mart.v_stock_current
WHERE is_deficit = 1
  AND avg_daily_out_30d > 0
ORDER BY cover_days, product_name
LIMIT 20;

-- @name: 10. ABC-анализ товаров по сумме отгрузок (окно с накопительной долей)
WITH by_product AS
         (SELECT product_id, toFloat64(sum(shipped_amount)) AS amount
          FROM mart.v_turnover
          GROUP BY product_id
          HAVING amount > 0),
     ranked AS
         (SELECT amount,
                 sum(amount) OVER (ORDER BY amount DESC, product_id ROWS UNBOUNDED PRECEDING)
                     / sum(amount) OVER () AS cum_share
          FROM by_product)
SELECT multiIf(cum_share <= 0.80, 'A', cum_share <= 0.95, 'B', 'C') AS abc_class,
       count()                                                      AS products,
       round(sum(amount))                                           AS total_amount
FROM ranked
GROUP BY abc_class
ORDER BY abc_class;

-- @name: 11. Отгрузки по кварталам и к тому же кварталу прошлого года (окно)
WITH quarterly AS
         (SELECT toStartOfQuarter(movement_date)                        AS quarter,
                 toFloat64(sumIf(quantity, movement_type = 'SHIPMENT')) AS shipped
          FROM dwh.v_movement
          GROUP BY quarter)
SELECT quarter,
       shipped,
       lagInFrame(shipped, 4) OVER (ORDER BY quarter)                          AS year_ago,
       if(year_ago > 0, round(100 * (shipped - year_ago) / year_ago, 1), NULL) AS yoy_pct
FROM quarterly
ORDER BY quarter;

-- @name: 12. Накопительный баланс самого активного товара за последние 15 дней (окно)
WITH top_product AS
         (SELECT product_id
          FROM dwh.fact_stock_movement
          GROUP BY product_id
          ORDER BY count() DESC, product_id
          LIMIT 1),
     daily AS
         (SELECT movement_date, sum(quantity_signed) AS net_qty
          FROM dwh.v_movement
          WHERE product_id IN (SELECT product_id FROM top_product)
          GROUP BY movement_date)
SELECT movement_date,
       net_qty,
       sum(net_qty) OVER (ORDER BY movement_date) AS running_balance
FROM daily
ORDER BY movement_date DESC
LIMIT 15;

-- @name: 13. История версий товара (SCD2): товары, у которых менялись цена, название или категория
SELECT sku, name, category_name, list_price, valid_from, valid_to
FROM dwh.v_dim_product
WHERE product_id IN (SELECT product_id FROM dwh.dim_product FINAL GROUP BY product_id HAVING count() > 1)
ORDER BY sku, valid_from
LIMIT 30;

-- @name: 14. Отгрузки по категориям на момент продажи (SCD2)
SELECT category_name         AS category,
       round(sum(amount), 0) AS shipped_amount,
       count()               AS ops
FROM dwh.v_movement
WHERE movement_type = 'SHIPMENT'
GROUP BY category
ORDER BY shipped_amount DESC
LIMIT 10;