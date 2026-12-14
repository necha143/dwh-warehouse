-- SCD1: берём последнее состояние каждой категории из батча
INSERT INTO dwh.dim_category (category_id, name, is_deleted, batch_id, source_modified_at, _version)
SELECT category_id,
       name,
       is_deleted,
       batch_id,
       source_modified_at,
       toUInt64(toUnixTimestamp64Micro(source_modified_at))
FROM stg.stg_category
WHERE batch_id = ${batch_id}
ORDER BY category_id, source_modified_at DESC
LIMIT 1 BY category_id
