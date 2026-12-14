package ru.itmo.dwh.service.generator;

import ru.itmo.dwh.exception.DbException;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Random;
import java.util.UUID;

/**
 * Пакетная запись документов и движений в PostgreSQL (сырой JDBC: сотни тысяч строк, JPA тут был бы
 * заметно медленнее из-за накладных расходов на сущности).
 * Идентификаторы UUID задаёт сам писатель из генератора с фиксированным seed (воспроизводимость),
 * номера документов продолжают нумерацию по числу уже существующих. Все буферы сбрасываются вместе,
 * в порядке зависимостей внешних ключей (заголовок документа раньше строк и движений).
 */
final class PgWriter implements AutoCloseable {

    private final Connection c;
    private final int batchSize;
    private final Random idRandom;
    private int pending;

    private final PreparedStatement psReceipt;
    private final PreparedStatement psReceiptItem;
    private final PreparedStatement psShipment;
    private final PreparedStatement psShipmentItem;
    private final PreparedStatement psTransfer;
    private final PreparedStatement psTransferItem;
    private final PreparedStatement psMovement;

    private long receiptNo;
    private long shipmentNo;
    private long transferNo;
    private long movementsWritten;

    PgWriter(Connection c, int batchSize, Random idRandom) {
        this.c = c;
        this.batchSize = batchSize;
        this.idRandom = idRandom;
        try {
            c.setAutoCommit(false);
            psReceipt = c.prepareStatement("INSERT INTO wh.receipt (id, doc_number, supplier_id, warehouse_id, receipt_ts) VALUES (?,?,?,?,?)");
            psReceiptItem = c.prepareStatement("INSERT INTO wh.receipt_item (id, receipt_id, product_id, quantity, unit_price) VALUES (?,?,?,?,?)");
            psShipment = c.prepareStatement("INSERT INTO wh.shipment (id, doc_number, warehouse_id, customer_name, shipment_ts) VALUES (?,?,?,?,?)");
            psShipmentItem = c.prepareStatement("INSERT INTO wh.shipment_item (id, shipment_id, product_id, quantity, unit_price) VALUES (?,?,?,?,?)");
            psTransfer = c.prepareStatement("INSERT INTO wh.transfer (id, doc_number, from_warehouse_id, to_warehouse_id, transfer_ts) VALUES (?,?,?,?,?)");
            psTransferItem = c.prepareStatement("INSERT INTO wh.transfer_item (id, transfer_id, product_id, quantity) VALUES (?,?,?,?)");
            psMovement = c.prepareStatement("INSERT INTO wh.stock_movement (id, product_id, warehouse_id, counterparty_warehouse_id, "
                    + "supplier_id, movement_type_id, quantity, unit_price, movement_ts, doc_type, doc_id, doc_line_id) "
                    + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?)");
            receiptNo = count("wh.receipt");
            shipmentNo = count("wh.shipment");
            transferNo = count("wh.transfer");
            c.commit();
        } catch (SQLException e) {
            throw new DbException("PgWriter: ошибка инициализации", e);
        }
    }

    private long count(String table) throws SQLException {
        try (Statement st = c.createStatement(); var rs = st.executeQuery("SELECT count(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private UUID newId() {
        return Ids.next(idRandom);
    }

    private static OffsetDateTime utc(LocalDateTime ts) {
        return ts.atOffset(ZoneOffset.UTC);
    }

    long movementsWritten() {
        return movementsWritten;
    }

    // документы

    UUID newReceipt(UUID supplierId, UUID warehouseId, LocalDateTime ts) {
        UUID id = newId();
        try {
            psReceipt.setObject(1, id);
            psReceipt.setString(2, String.format("RC-%08d", ++receiptNo));
            psReceipt.setObject(3, supplierId);
            psReceipt.setObject(4, warehouseId);
            psReceipt.setObject(5, utc(ts));
            psReceipt.addBatch();
        } catch (SQLException e) {
            throw new DbException("receipt", e);
        }
        tick();
        return id;
    }

    UUID newReceiptItem(UUID receiptId, UUID productId, BigDecimal qty, BigDecimal price) {
        UUID id = newId();
        try {
            psReceiptItem.setObject(1, id);
            psReceiptItem.setObject(2, receiptId);
            psReceiptItem.setObject(3, productId);
            psReceiptItem.setBigDecimal(4, qty);
            psReceiptItem.setBigDecimal(5, price);
            psReceiptItem.addBatch();
        } catch (SQLException e) {
            throw new DbException("receipt_item", e);
        }
        tick();
        return id;
    }

    UUID newShipment(UUID warehouseId, String customer, LocalDateTime ts) {
        UUID id = newId();
        try {
            psShipment.setObject(1, id);
            psShipment.setString(2, String.format("SH-%08d", ++shipmentNo));
            psShipment.setObject(3, warehouseId);
            psShipment.setString(4, customer);
            psShipment.setObject(5, utc(ts));
            psShipment.addBatch();
        } catch (SQLException e) {
            throw new DbException("shipment", e);
        }
        tick();
        return id;
    }

    UUID newShipmentItem(UUID shipmentId, UUID productId, BigDecimal qty, BigDecimal price) {
        UUID id = newId();
        try {
            psShipmentItem.setObject(1, id);
            psShipmentItem.setObject(2, shipmentId);
            psShipmentItem.setObject(3, productId);
            psShipmentItem.setBigDecimal(4, qty);
            psShipmentItem.setBigDecimal(5, price);
            psShipmentItem.addBatch();
        } catch (SQLException e) {
            throw new DbException("shipment_item", e);
        }
        tick();
        return id;
    }

    UUID newTransfer(UUID fromWarehouseId, UUID toWarehouseId, LocalDateTime ts) {
        UUID id = newId();
        try {
            psTransfer.setObject(1, id);
            psTransfer.setString(2, String.format("TR-%08d", ++transferNo));
            psTransfer.setObject(3, fromWarehouseId);
            psTransfer.setObject(4, toWarehouseId);
            psTransfer.setObject(5, utc(ts));
            psTransfer.addBatch();
        } catch (SQLException e) {
            throw new DbException("transfer", e);
        }
        tick();
        return id;
    }

    UUID newTransferItem(UUID transferId, UUID productId, BigDecimal qty) {
        UUID id = newId();
        try {
            psTransferItem.setObject(1, id);
            psTransferItem.setObject(2, transferId);
            psTransferItem.setObject(3, productId);
            psTransferItem.setBigDecimal(4, qty);
            psTransferItem.addBatch();
        } catch (SQLException e) {
            throw new DbException("transfer_item", e);
        }
        tick();
        return id;
    }

    // движение

    void newMovement(UUID productId, UUID warehouseId, UUID counterpartyWarehouseId, UUID supplierId, UUID typeId,
                     BigDecimal qty, BigDecimal price, LocalDateTime ts, String docType, UUID docId, UUID docLineId) {
        try {
            psMovement.setObject(1, newId());
            psMovement.setObject(2, productId);
            psMovement.setObject(3, warehouseId);
            setUuid(psMovement, 4, counterpartyWarehouseId);
            setUuid(psMovement, 5, supplierId);
            psMovement.setObject(6, typeId);
            psMovement.setBigDecimal(7, qty);
            psMovement.setBigDecimal(8, price);
            psMovement.setObject(9, utc(ts));
            psMovement.setString(10, docType);
            psMovement.setObject(11, docId);
            psMovement.setObject(12, docLineId);
            psMovement.addBatch();
        } catch (SQLException e) {
            throw new DbException("stock_movement", e);
        }
        movementsWritten++;
        tick();
    }

    private static void setUuid(PreparedStatement ps, int idx, UUID v) throws SQLException {
        if (v == null) {
            ps.setNull(idx, Types.OTHER);
        } else {
            ps.setObject(idx, v);
        }
    }

    // служебное

    private void tick() {
        if (++pending >= batchSize) {
            flush();
        }
    }

    void flush() {
        try {
            psReceipt.executeBatch();
            psReceiptItem.executeBatch();
            psShipment.executeBatch();
            psShipmentItem.executeBatch();
            psTransfer.executeBatch();
            psTransferItem.executeBatch();
            psMovement.executeBatch();
            c.commit();
            pending = 0;
        } catch (SQLException e) {
            try {
                c.rollback();
            } catch (SQLException ignored) {
                // откат не удался, основная ошибка важнее
            }
            throw new DbException("PgWriter.flush: " + e.getMessage(), e);
        }
    }

    static BigDecimal qty(long q) {
        return BigDecimal.valueOf(q).setScale(3);
    }

    static BigDecimal money(double v) {
        return BigDecimal.valueOf(Math.round(v * 100), 2).setScale(4);
    }

    @Override
    public void close() {
        try {
            psReceipt.close();
            psReceiptItem.close();
            psShipment.close();
            psShipmentItem.close();
            psTransfer.close();
            psTransferItem.close();
            psMovement.close();
            c.close();
        } catch (SQLException e) {
            throw new DbException("PgWriter.close", e);
        }
    }
}
