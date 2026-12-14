-- Контроль качества движений текущего батча.
-- Каждая строка получает код причины отклонения ('' = строка чистая), правила идут по приоритету.
-- Результат пишется в stg.stg_movement_dq: оттуда чистые строки идут в факт, остальные в карантин.
INSERT INTO stg.stg_movement_dq
(batch_id, extracted_at, movement_id, product_id, warehouse_id, counterparty_warehouse_id, supplier_id,
 movement_type_id, movement_type_code, direction, quantity, unit_price, movement_ts, doc_type, doc_id,
 doc_line_id, source_created_at, source_modified_at, reject_code, reject_text, raw_payload)
WITH
    -- «пустой» UUID: им заменяются отсутствующие ссылки (поставщик, склад-контрагент, документ)
    toUUID('00000000-0000-0000-0000-000000000000') AS no_id,

    -- 1. строки батча + номер копии внутри одного документа (2, 3... = дубль внутри батча)
    batch AS
    (
        SELECT *,
               row_number() OVER (PARTITION BY doc_type, doc_id, doc_line_id, movement_type_id
                                  ORDER BY movement_id) AS copy_no
        FROM stg.stg_stock_movement
        WHERE batch_id = ${batch_id}),

              -- 2. те же документы, уже загруженные в факт прошлыми запусками (дубль с прошлой загрузкой)
              loaded
              AS
              (
              SELECT toString(doc_type) AS l_doc_type, doc_id AS l_doc_id, doc_line_id AS l_doc_line_id, movement_type_id AS l_type_id, min (movement_id) AS l_movement_id
              FROM dwh.fact_stock_movement
              WHERE doc_id IN (SELECT doc_id FROM batch)
              GROUP BY l_doc_type, l_doc_id, l_doc_line_id, l_type_id),

                  -- 3. проверки: первое сработавшее правило = причина отклонения
                  checked AS
                  (
              SELECT
                  b.*, t.code AS type_code, t.direction AS type_direction, multiIf(
                  b.quantity IS NULL OR b.unit_price IS NULL
                  OR b.doc_type IS NULL OR b.doc_id IS NULL OR b.doc_line_id IS NULL, 'MISSING_REQUIRED', b.quantity <= 0, 'BAD_QUANTITY', b.unit_price < 0, 'BAD_PRICE', toDate(b.movement_ts) NOT BETWEEN toDate('${min_date}') AND toDate('${max_date}'), 'BAD_DATE', b.product_id NOT IN (SELECT product_id FROM dwh.dim_product), 'UNKNOWN_PRODUCT', b.warehouse_id NOT IN (SELECT warehouse_id FROM dwh.dim_warehouse), 'UNKNOWN_WAREHOUSE', b.counterparty_warehouse_id IS NOT NULL
                  AND b.counterparty_warehouse_id NOT IN (SELECT warehouse_id FROM dwh.dim_warehouse), 'UNKNOWN_WAREHOUSE', b.supplier_id IS NOT NULL
                  AND b.supplier_id NOT IN (SELECT supplier_id FROM dwh.dim_supplier), 'UNKNOWN_SUPPLIER', t.code = '', 'UNKNOWN_MOVEMENT_TYPE', b.quantity > ${max_qty}, 'IMPOSSIBLE_OP', t.code = 'RECEIPT' AND b.supplier_id IS NULL, 'IMPOSSIBLE_OP', t.code IN ('TRANSFER_OUT', 'TRANSFER_IN')
                  AND (b.counterparty_warehouse_id IS NULL
                  OR b.counterparty_warehouse_id = b.warehouse_id), 'IMPOSSIBLE_OP', b.copy_no > 1
                  OR (l.l_movement_id != no_id AND l.l_movement_id != b.movement_id), 'DUPLICATE', '') AS reject_code
              FROM batch AS b
                  LEFT JOIN (SELECT movement_type_id AS type_id, code, direction FROM dwh.dim_movement_type FINAL) AS t
              ON b.movement_type_id = t.type_id
                  LEFT JOIN loaded AS l
                  ON b.doc_type = l.l_doc_type AND b.doc_id = l.l_doc_id
                  AND b.doc_line_id = l.l_doc_line_id AND b.movement_type_id = l.l_type_id
                  )

              SELECT
                  batch_id, extracted_at, movement_id, product_id, warehouse_id, ifNull(counterparty_warehouse_id, no_id), ifNull(supplier_id, no_id), movement_type_id, type_code, type_direction, ifNull(quantity, toDecimal64(0, 3)), ifNull(unit_price, toDecimal64(0, 4)), movement_ts, ifNull(doc_type, ''), ifNull(doc_id, no_id), ifNull(doc_line_id, no_id), source_created_at, source_modified_at, reject_code,
                  -- текст причины для карантина
                  map('MISSING_REQUIRED', 'Не заполнено обязательное поле (количество, цена или документ-основание)', 'BAD_QUANTITY', 'Количество должно быть больше нуля', 'BAD_PRICE', 'Цена не может быть отрицательной', 'BAD_DATE', 'Дата операции вне допустимого диапазона', 'UNKNOWN_PRODUCT', 'Товар отсутствует в dim_product (нарушение ссылочной целостности)', 'UNKNOWN_WAREHOUSE', 'Склад отсутствует в dim_warehouse (нарушение ссылочной целостности)', 'UNKNOWN_SUPPLIER', 'Поставщик отсутствует в dim_supplier (нарушение ссылочной целостности)', 'UNKNOWN_MOVEMENT_TYPE', 'Неизвестный тип движения', 'IMPOSSIBLE_OP', 'Логически невозможная операция (абсурдное количество, приход без поставщика или перемещение без корректного склада-контрагента)', 'DUPLICATE', 'Дубль: движение по этому документу и строке уже существует')[reject_code],
                  -- исходная строка источника в JSON (для разбора отклонённых записей)
                  trimRight(formatRow('JSONEachRow', movement_id, product_id, warehouse_id, counterparty_warehouse_id, supplier_id, movement_type_id, quantity, unit_price, movement_ts, doc_type, doc_id, doc_line_id))
              FROM checked