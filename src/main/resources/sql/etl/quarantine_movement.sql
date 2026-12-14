-- Отклонённые движения -> карантин (с причиной и исходной строкой в JSON)
INSERT INTO ctl.quarantine (entity, source_id, source_version, reason_code, reason_text, raw_payload, batch_id,
                            rejected_at)
SELECT 'stock_movement',
       movement_id,
       toUInt64(toUnixTimestamp64Micro(source_modified_at)),
       reject_code,
       reject_text,
       raw_payload,
       batch_id,
       now()
FROM stg.stg_movement_dq
WHERE batch_id = ${batch_id}
  AND reject_code != ''
