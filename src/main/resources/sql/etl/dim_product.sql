INSERT INTO dwh.dim_product
(product_key, product_id, sku, name, category_id, category_name, primary_supplier_id, unit,
 unit_cost, list_price, is_active, is_deleted, valid_from, attr_hash, batch_id, source_modified_at, _version)
WITH
    -- 1. последнее состояние каждого товара из батча + хэш отслеживаемых атрибутов
    incoming AS
        (SELECT *,
                cityHash64(sku, name, category_id, primary_supplier_id, unit,
                           unit_cost, list_price, is_active, is_deleted) AS attr_hash
         FROM stg.stg_product
         WHERE batch_id = ${batch_id}
         ORDER BY product_id, source_modified_at DESC
         LIMIT 1 BY product_id),
    -- 2. текущая (последняя) версия каждого товара в хранилище
    latest AS
        (SELECT product_id, argMax(attr_hash, valid_from) AS latest_hash, count() AS versions
         FROM dwh.dim_product
         GROUP BY product_id),
    -- 3. название категории (для отчётов «по категории на момент продажи»)
    categories AS
        (SELECT category_id, argMax(name, _version) AS category_name
         FROM dwh.dim_category
         GROUP BY category_id)
SELECT cityHash64(i.product_id, toUnixTimestamp64Micro(valid_from)), -- ключ версии
       i.product_id,
       i.sku,
       i.name,
       i.category_id,
       c.category_name,
       i.primary_supplier_id,
       i.unit,
       i.unit_cost,
       i.list_price,
       i.is_active,
       i.is_deleted,
       -- первая версия действует «с начала времён», следующие с момента изменения в источнике
       if(l.versions = 0, toDateTime64('1970-01-01 00:00:01', 6), i.source_modified_at) AS valid_from,
       i.attr_hash,
       i.batch_id,
       i.source_modified_at,
       toUInt64(toUnixTimestamp64Micro(i.source_modified_at))
FROM incoming AS i
         LEFT JOIN latest AS l ON i.product_id = l.product_id
         LEFT JOIN categories AS c ON i.category_id = c.category_id
WHERE l.versions = 0 -- товара ещё нет в хранилище
   OR l.latest_hash != i.attr_hash -- атрибуты изменились