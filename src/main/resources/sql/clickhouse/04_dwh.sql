-- Календарь
CREATE TABLE IF NOT EXISTS dwh.dim_date
(
    date         Date,
    date_key     UInt32,
    year         UInt16,
    quarter      UInt8,
    month        UInt8,
    month_name   LowCardinality(String),
    week         UInt8,
    day_of_month UInt8,
    day_of_week  UInt8,
    day_name     LowCardinality(String),
    is_weekend   UInt8
) ENGINE = MergeTree
ORDER BY date;

-- SCD1-измерения: атрибуты перезаписываются. Суррогатный ключ не нужен,
-- бизнес-ключ из источника стабилен. ReplacingMergeTree(_version) оставляет
-- последнюю версию строки. Строка с ключом 0 = «неизвестно».
CREATE TABLE IF NOT EXISTS dwh.dim_category
(
    category_id        UUID,
    name               String,
    is_deleted         UInt8,
    batch_id           UInt64,
    source_modified_at DateTime64(6),
    _version           UInt64
) ENGINE = ReplacingMergeTree(_version)
ORDER BY category_id;

CREATE TABLE IF NOT EXISTS dwh.dim_supplier
(
    supplier_id        UUID,
    name               String,
    country            LowCardinality(String),
    phone              String,
    is_active          UInt8,
    is_deleted         UInt8,
    batch_id           UInt64,
    source_modified_at DateTime64(6),
    _version           UInt64
) ENGINE = ReplacingMergeTree(_version)
ORDER BY supplier_id;

CREATE TABLE IF NOT EXISTS dwh.dim_warehouse
(
    warehouse_id       UUID,
    code               String,
    name               String,
    city               LowCardinality(String),
    is_active          UInt8,
    is_deleted         UInt8,
    batch_id           UInt64,
    source_modified_at DateTime64(6),
    _version           UInt64
) ENGINE = ReplacingMergeTree(_version)
ORDER BY warehouse_id;

CREATE TABLE IF NOT EXISTS dwh.dim_movement_type
(
    movement_type_id UUID,
    code             LowCardinality(String),
    name             String,
    direction        Int8,
    batch_id         UInt64,
    _version         UInt64
) ENGINE = ReplacingMergeTree(_version)
ORDER BY movement_type_id;

-- SCD2-измерение товара: на каждое изменение отслеживаемых атрибутов
-- (название, категория, цены, поставщик, единица, активность) создаётся новая
-- версия. product_key = cityHash64(product_id, valid_from) детерминирован,
-- поэтому повторный запуск ETL даёт тот же ключ. valid_to не хранится
-- (в ClickHouse нет дешёвого UPDATE): он вычисляется во view v_dim_product.
CREATE TABLE IF NOT EXISTS dwh.dim_product
(
    product_key         UInt64,
    product_id          UUID,
    sku                 String,
    name                String,
    category_id         UUID,
    category_name       LowCardinality(String),
    primary_supplier_id UUID,
    unit                LowCardinality(String),
    unit_cost           Decimal(14, 4),
    list_price          Decimal(14, 4),
    is_active           UInt8,
    is_deleted          UInt8,
    valid_from          DateTime64(6),
    attr_hash           UInt64,
    batch_id            UInt64,
    source_modified_at  DateTime64(6),
    _version            UInt64
) ENGINE = ReplacingMergeTree(_version)
ORDER BY (product_id, valid_from);

CREATE VIEW IF NOT EXISTS dwh.v_dim_product AS
SELECT product_key,
       product_id,
       sku,
       name,
       category_id,
       category_name,
       primary_supplier_id,
       unit,
       unit_cost,
       list_price,
       is_active,
       is_deleted,
       valid_from,
       leadInFrame(valid_from, 1, toDateTime64('2999-12-31 00:00:00', 6)) OVER (
           PARTITION BY product_id ORDER BY valid_from
           ROWS BETWEEN CURRENT ROW AND 1 FOLLOWING) AS valid_to
FROM dwh.dim_product FINAL;

-- Факт движений.
-- ENGINE ReplacingMergeTree(_version): если движение скорректировано в источнике,
--   новая версия строки (больший _version) заменяет старую при слиянии кусков.
-- ORDER BY (movement_date, warehouse_id, product_id, movement_id): аналитика почти
--   всегда режет по периоду, затем группирует по складу и товару. movement_id в
--   конце делает ключ уникальным, на нём работает дедупликация Replacing.
--   Поля ключа (дата, склад, товар) у существующего движения менять нельзя.
-- PARTITION BY toYYYYMM: месячные партиции (12-36 штук на 1-3 года) удобно
--   отсекать и удалять, и не плодят лишних кусков.
CREATE TABLE IF NOT EXISTS dwh.fact_stock_movement
(
    movement_id               UUID,
    movement_date             Date,
    movement_ts               DateTime,
    warehouse_id              UUID,
    product_id                UUID,
    product_key               UInt64,
    supplier_id               UUID,
    counterparty_warehouse_id UUID,
    movement_type_id          UUID,
    movement_type             LowCardinality(String),
    direction                 Int8,
    doc_type                  LowCardinality(String),
    doc_id                    UUID,
    doc_line_id               UUID,
    quantity                  Decimal(14, 3),
    quantity_signed           Decimal(14, 3),
    unit_price                Decimal(14, 4),
    amount                    Decimal(18, 4),
    source_created_at         DateTime64(6),
    source_modified_at        DateTime64(6),
    batch_id                  UInt64,
    _version                  UInt64
) ENGINE = ReplacingMergeTree(_version)
PARTITION BY toYYYYMM(movement_date)
ORDER BY (movement_date, warehouse_id, product_id, movement_id);


-- =====================================================================
-- Представления для аналитики
-- =====================================================================

-- Текущая (последняя) версия каждого товара
CREATE VIEW IF NOT EXISTS dwh.v_product_current AS
SELECT product_id,
       product_key,
       sku,
       name,
       category_id,
       category_name,
       primary_supplier_id,
       unit_cost,
       list_price,
       is_active
FROM dwh.dim_product FINAL
ORDER BY product_id, valid_from DESC
LIMIT 1 BY product_id;

-- Движения с названиями: факт без старых версий строк + товар, склад, поставщик.
-- Название и категория товара берутся из версии, действовавшей на момент движения (SCD2).
CREATE VIEW IF NOT EXISTS dwh.v_movement AS
SELECT f.*,
       p.sku           AS sku,
       p.name          AS product_name,
       p.category_name AS category_name,
       w.name          AS warehouse_name,
       s.name          AS supplier_name
FROM dwh.fact_stock_movement AS f FINAL
LEFT JOIN (SELECT product_key, sku, name, category_name FROM dwh.dim_product FINAL) AS p
ON f.product_key = p.product_key
    LEFT JOIN (SELECT warehouse_id AS w_id, name FROM dwh.dim_warehouse FINAL) AS w
    ON f.warehouse_id = w.w_id
    LEFT JOIN (SELECT supplier_id AS s_id, name FROM dwh.dim_supplier FINAL) AS s
    ON f.supplier_id = s.s_id