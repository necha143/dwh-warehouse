-- =====================================================================
-- ctl: служебный слой ETL (журнал, водяные знаки, карантин)
-- =====================================================================

-- Журнал запусков ETL. Одна строка на запуск. Пишется дважды:
-- в начале (RUNNING, _version=1) и в конце (SUCCESS / FAILED, _version=2).
-- ReplacingMergeTree оставляет строку с максимальным _version.
CREATE TABLE IF NOT EXISTS ctl.etl_log
(
    batch_id      UInt64,
    mode          LowCardinality(String),
    started_at    DateTime64(3),
    finished_at   DateTime64(3),
    status        LowCardinality(String),
    rows_read     UInt64,
    rows_loaded   UInt64,
    rows_rejected UInt64,
    error_message String,
    _version      UInt8
) ENGINE = ReplacingMergeTree(_version)
ORDER BY batch_id;

-- Детализация запуска по сущностям
CREATE TABLE IF NOT EXISTS ctl.etl_log_entity
(
    batch_id       UInt64,
    entity         LowCardinality(String),
    rows_read      UInt64,
    rows_loaded    UInt64,
    rows_rejected  UInt64,
    watermark_from DateTime64(6),
    watermark_to   DateTime64(6),
    finished_at    DateTime64(3)
) ENGINE = MergeTree
ORDER BY (batch_id, entity);

-- Водяные знаки (high-water mark) по сущностям. Двигаются ТОЛЬКО после
-- полного успеха запуска. Поэтому при сбое повторный запуск перечитает
-- тот же диапазон.
CREATE TABLE IF NOT EXISTS ctl.etl_watermark
(
    entity       LowCardinality(String),
    watermark_ts DateTime64(6),
    batch_id     UInt64
) ENGINE = ReplacingMergeTree(batch_id)
ORDER BY entity;

-- Карантин: отклонённые записи с причиной. Одинаковая версия одной и той же
-- записи при повторном запуске заменяется (ключ сортировки), дублей нет.
CREATE TABLE IF NOT EXISTS ctl.quarantine
(
    entity         LowCardinality(String),
    source_id      UUID,
    source_version UInt64,
    reason_code    LowCardinality(String),
    reason_text    String,
    raw_payload    String,
    batch_id       UInt64,
    rejected_at    DateTime
) ENGINE = ReplacingMergeTree(batch_id)
ORDER BY (entity, source_id, source_version, reason_code)
