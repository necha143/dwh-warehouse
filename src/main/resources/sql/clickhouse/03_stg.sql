-- =====================================================================
-- stg: промежуточный слой. Сырые данные «как в источнике» + технические
-- атрибуты (batch_id, extracted_at, source_modified_at). Типы мягкие
-- (Nullable там, где в OLTP возможна «грязь»), чтобы любая запись
-- гарантированно доехала до проверки качества, а не упала при вставке.
-- Хранение: TTL 14 дней по extracted_at (автоочистка средствами ClickHouse).
-- =====================================================================

CREATE TABLE IF NOT EXISTS stg.stg_category
(
    batch_id           UInt64,
    extracted_at       DateTime,
    category_id        UUID,
    name               String,
    is_deleted         UInt8,
    source_created_at  DateTime64(6),
    source_modified_at DateTime64(6)
) ENGINE = MergeTree
ORDER BY (batch_id, category_id)
TTL extracted_at + INTERVAL 14 DAY;

CREATE TABLE IF NOT EXISTS stg.stg_supplier
(
    batch_id           UInt64,
    extracted_at       DateTime,
    supplier_id        UUID,
    name               String,
    country            String,
    phone              String,
    is_active          UInt8,
    is_deleted         UInt8,
    source_created_at  DateTime64(6),
    source_modified_at DateTime64(6)
) ENGINE = MergeTree
ORDER BY (batch_id, supplier_id)
TTL extracted_at + INTERVAL 14 DAY;

CREATE TABLE IF NOT EXISTS stg.stg_warehouse
(
    batch_id           UInt64,
    extracted_at       DateTime,
    warehouse_id       UUID,
    code               String,
    name               String,
    city               String,
    is_active          UInt8,
    is_deleted         UInt8,
    source_created_at  DateTime64(6),
    source_modified_at DateTime64(6)
) ENGINE = MergeTree
ORDER BY (batch_id, warehouse_id)
TTL extracted_at + INTERVAL 14 DAY;

CREATE TABLE IF NOT EXISTS stg.stg_product
(
    batch_id            UInt64,
    extracted_at        DateTime,
    product_id          UUID,
    sku                 String,
    name                String,
    category_id         UUID,
    primary_supplier_id UUID,
    unit                String,
    unit_cost           Decimal(14, 4),
    list_price          Decimal(14, 4),
    is_active           UInt8,
    is_deleted          UInt8,
    source_created_at   DateTime64(6),
    source_modified_at  DateTime64(6)
) ENGINE = MergeTree
ORDER BY (batch_id, product_id)
TTL extracted_at + INTERVAL 14 DAY;

CREATE TABLE IF NOT EXISTS stg.stg_movement_type
(
    batch_id         UInt64,
    extracted_at     DateTime,
    movement_type_id UUID,
    code             String,
    name             String,
    direction        Int8
) ENGINE = MergeTree
ORDER BY (batch_id, movement_type_id)
TTL extracted_at + INTERVAL 14 DAY;

-- Движения: количество, цена, документ и т.д. Nullable — чтобы принять «грязь»
CREATE TABLE IF NOT EXISTS stg.stg_stock_movement
(
    batch_id                  UInt64,
    extracted_at              DateTime,
    movement_id               UUID,
    product_id                UUID,
    warehouse_id              UUID,
    counterparty_warehouse_id Nullable(UUID),
    supplier_id               Nullable(UUID),
    movement_type_id          UUID,
    quantity                  Nullable(Decimal(14, 3)),
    unit_price                Nullable(Decimal(14, 4)),
    movement_ts               DateTime64(3),
    doc_type                  Nullable(String),
    doc_id                    Nullable(UUID),
    doc_line_id               Nullable(UUID),
    source_created_at         DateTime64(6),
    source_modified_at        DateTime64(6)
) ENGINE = MergeTree
ORDER BY (batch_id, movement_id)
TTL extracted_at + INTERVAL 14 DAY;

-- Результат контроля качества: каждая строка батча с кодом отклонения
-- (reject_code = '' означает «строка чистая»). Из неё грузятся факты и карантин.
CREATE TABLE IF NOT EXISTS stg.stg_movement_dq
(
    batch_id                  UInt64,
    extracted_at              DateTime,
    movement_id               UUID,
    product_id                UUID,
    warehouse_id              UUID,
    counterparty_warehouse_id UUID,
    supplier_id               UUID,
    movement_type_id          UUID,
    movement_type_code        LowCardinality(String),
    direction                 Int8,
    quantity                  Decimal(14, 3),
    unit_price                Decimal(14, 4),
    movement_ts               DateTime64(3),
    doc_type                  String,
    doc_id                    UUID,
    doc_line_id               UUID,
    source_created_at         DateTime64(6),
    source_modified_at        DateTime64(6),
    reject_code               LowCardinality(String),
    reject_text               String,
    raw_payload               String
) ENGINE = MergeTree
ORDER BY (batch_id, movement_id)
TTL extracted_at + INTERVAL 14 DAY
