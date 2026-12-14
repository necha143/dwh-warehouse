-- Загрузка чистых движений в факт.
-- Идемпотентность: версия движения, которая уже есть в факте, повторно не вставляется.
-- Скорректированное в источнике движение приходит с новой версией и вытесняет старую (ReplacingMergeTree).
INSERT INTO dwh.fact_stock_movement
(movement_id, movement_date, movement_ts, warehouse_id, product_id, product_key, supplier_id,
 counterparty_warehouse_id, movement_type_id, movement_type, direction, doc_type, doc_id, doc_line_id,
 quantity, quantity_signed, unit_price, amount, source_created_at, source_modified_at, batch_id, _version)
WITH
    -- 1. версии движений, которые уже есть в факте (за даты батча)
    already_loaded AS
        (SELECT movement_id, _version
         FROM dwh.fact_stock_movement
         WHERE movement_date BETWEEN toDate('${batch_min_date}') AND toDate('${batch_max_date}')),
    -- 2. новые чистые строки батча; версия строки = время изменения в источнике (микросекунды)
    fresh AS
        (SELECT *, toUInt64(toUnixTimestamp64Micro(source_modified_at)) AS version
         FROM stg.stg_movement_dq
         WHERE batch_id = ${batch_id}
           AND reject_code = ''
           AND (movement_id, version) NOT IN (SELECT movement_id, _version FROM already_loaded))
SELECT m.movement_id,
       toDate(m.movement_ts),
       toDateTime(m.movement_ts),
       m.warehouse_id,
       m.product_id,
       p.product_key,                             -- версия товара на момент движения (SCD2)
       m.supplier_id,
       m.counterparty_warehouse_id,
       m.movement_type_id,
       m.movement_type_code,
       m.direction,
       m.doc_type,
       m.doc_id,
       m.doc_line_id,
       m.quantity,
       m.quantity * m.direction,                  -- quantity_signed: + приход, − расход
       m.unit_price,
       toDecimal64(m.quantity * m.unit_price, 4), -- amount
       m.source_created_at,
       m.source_modified_at,
       m.batch_id,
       m.version
FROM fresh AS m
-- ASOF JOIN: последняя версия товара, начавшая действовать не позже регистрации движения
    ASOF LEFT JOIN (SELECT product_id, product_key, valid_from FROM dwh.dim_product) AS p
ON m.product_id = p.product_id AND m.source_created_at >= p.valid_from