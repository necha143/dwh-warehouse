-- SCD1: перезапись атрибутов поставщика (последнее состояние из батча)
INSERT INTO dwh.dim_supplier (supplier_id, name, country, phone, is_active, is_deleted, batch_id, source_modified_at,
                              _version)
SELECT supplier_id,
       name,
       country,
       phone,
       is_active,
       is_deleted,
       batch_id,
       source_modified_at,
       toUInt64(toUnixTimestamp64Micro(source_modified_at))
FROM stg.stg_supplier
WHERE batch_id = ${batch_id}
ORDER BY supplier_id, source_modified_at DESC
LIMIT 1 BY supplier_id
