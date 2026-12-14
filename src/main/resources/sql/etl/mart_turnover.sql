-- Витрина оборота (день x склад x товар).
-- Пересчитываются ТОЛЬКО срезы, которых коснулся батч; срез считается из факта целиком,
-- поэтому повторный пересчёт даёт те же числа (ReplacingMergeTree заменяет строку с тем же ключом).
INSERT INTO mart.turnover_daily
(movement_date, warehouse_id, product_id, received_qty, shipped_qty, transfer_in_qty, transfer_out_qty,
 received_amount, shipped_amount, turnover_amount, avg_price, ops_count, _version)
WITH
    -- срезы (день, склад, товар), затронутые текущим батчем
    touched AS
        (SELECT DISTINCT toDate(movement_ts) AS d, warehouse_id, product_id
         FROM stg.stg_movement_dq
         WHERE batch_id = ${batch_id}
           AND reject_code = '')
SELECT movement_date,
       warehouse_id,
       product_id,
       sumIf(quantity, movement_type = 'RECEIPT')      AS received_qty,
       sumIf(quantity, movement_type = 'SHIPMENT')     AS shipped_qty,
       sumIf(quantity, movement_type = 'TRANSFER_IN')  AS transfer_in_qty,
       sumIf(quantity, movement_type = 'TRANSFER_OUT') AS transfer_out_qty,
       sumIf(amount, movement_type = 'RECEIPT')        AS received_amount,
       sumIf(amount, movement_type = 'SHIPMENT')       AS shipped_amount,
       received_amount + shipped_amount                AS turnover_amount,
       if(received_qty + shipped_qty > 0,
          toDecimal64(turnover_amount / (received_qty + shipped_qty), 4),
          toDecimal64(0, 4))                           AS avg_price,
       toUInt32(count())                               AS ops_count,
       ${version}
FROM dwh.fact_stock_movement FINAL
WHERE (movement_date, warehouse_id, product_id) IN (SELECT d, warehouse_id, product_id FROM touched)
GROUP BY movement_date, warehouse_id, product_id