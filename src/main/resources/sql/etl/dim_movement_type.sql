-- Справочник типов движений (статический): повторная вставка заменяет строки
INSERT INTO dwh.dim_movement_type (movement_type_id, code, name, direction, batch_id, _version)
SELECT movement_type_id, code, name, direction, batch_id, 1
FROM stg.stg_movement_type
WHERE batch_id = ${batch_id}
