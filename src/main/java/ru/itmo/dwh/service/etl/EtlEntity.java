package ru.itmo.dwh.service.etl;

import ru.itmo.dwh.mapper.StagingRowMapper;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;

/**
 * Описание сущности источника: что читать из PostgreSQL и как положить в staging ClickHouse.
 * incremental = true: читаем по modified_at в окне (watermark, upper]; false: справочник читается целиком.
 * Преобразование строки выполняет {@link StagingRowMapper}.
 */
record EtlEntity(String name, String pgSql, String chInsert, boolean incremental, Binder binder) {

    /** Момент последнего изменения строки: updated_at пуст, пока строку не меняли. */
    private static final String CHANGED = "COALESCE(updated_at, created_at)";
    private static final String WINDOW = " WHERE " + CHANGED + " > ? AND " + CHANGED + " <= ?";

    @FunctionalInterface
    interface Binder {
        void bind(ResultSet rs, PreparedStatement ps, long batchId, Timestamp extractedAt) throws SQLException;
    }

    static final EtlEntity CATEGORY = new EtlEntity("category",
            "SELECT id, name, is_deleted, created_at, " + CHANGED + " FROM wh.category" + WINDOW,
            "INSERT INTO stg.stg_category (batch_id, extracted_at, category_id, name, is_deleted, "
                    + "source_created_at, source_modified_at) VALUES (?,?,?,?,?,?,?)",
            true, StagingRowMapper::category);

    static final EtlEntity SUPPLIER = new EtlEntity("supplier",
            "SELECT id, name, country, COALESCE(phone, ''), is_active, is_deleted, created_at, " + CHANGED
                    + " FROM wh.supplier" + WINDOW,
            "INSERT INTO stg.stg_supplier (batch_id, extracted_at, supplier_id, name, country, phone, is_active, "
                    + "is_deleted, source_created_at, source_modified_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
            true, StagingRowMapper::supplier);

    static final EtlEntity WAREHOUSE = new EtlEntity("warehouse",
            "SELECT id, code, name, city, is_active, is_deleted, created_at, " + CHANGED
                    + " FROM wh.warehouse" + WINDOW,
            "INSERT INTO stg.stg_warehouse (batch_id, extracted_at, warehouse_id, code, name, city, is_active, "
                    + "is_deleted, source_created_at, source_modified_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
            true, StagingRowMapper::warehouse);

    static final EtlEntity PRODUCT = new EtlEntity("product",
            "SELECT id, sku, name, category_id, primary_supplier_id, unit, unit_cost, list_price, "
                    + "is_active, is_deleted, created_at, " + CHANGED + " FROM wh.product" + WINDOW,
            "INSERT INTO stg.stg_product (batch_id, extracted_at, product_id, sku, name, category_id, "
                    + "primary_supplier_id, unit, unit_cost, list_price, is_active, is_deleted, "
                    + "source_created_at, source_modified_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            true, StagingRowMapper::product);

    static final EtlEntity MOVEMENT_TYPE = new EtlEntity("movement_type",
            "SELECT id, code, name, direction FROM wh.movement_type",
            "INSERT INTO stg.stg_movement_type (batch_id, extracted_at, movement_type_id, code, name, direction) "
                    + "VALUES (?,?,?,?,?,?)",
            false, StagingRowMapper::movementType);

    static final EtlEntity STOCK_MOVEMENT = new EtlEntity("stock_movement",
            "SELECT id, product_id, warehouse_id, counterparty_warehouse_id, supplier_id, movement_type_id, "
                    + "quantity, unit_price, movement_ts, doc_type, doc_id, doc_line_id, created_at, " + CHANGED
                    + " FROM wh.stock_movement" + WINDOW,
            "INSERT INTO stg.stg_stock_movement (batch_id, extracted_at, movement_id, product_id, warehouse_id, "
                    + "counterparty_warehouse_id, supplier_id, movement_type_id, quantity, unit_price, movement_ts, "
                    + "doc_type, doc_id, doc_line_id, source_created_at, source_modified_at) "
                    + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            true, StagingRowMapper::stockMovement);
}
