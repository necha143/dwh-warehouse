-- SCD1: перезапись атрибутов склада
INSERT INTO dwh.dim_warehouse (warehouse_id, code, name, city, is_active, is_deleted, batch_id, source_modified_at,
                               _version)
SELECT warehouse_id,
       code,
       name,
       city,
       is_active,
       is_deleted,
       batch_id,
       source_modified_at,
       toUInt64(toUnixTimestamp64Micro(source_modified_at))
FROM stg.stg_warehouse
WHERE batch_id = ${batch_id}
ORDER BY warehouse_id, source_modified_at DESC
LIMIT 1 BY warehouse_id
