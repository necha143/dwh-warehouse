package ru.itmo.dwh.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Движение товара. quantity, unit_price и doc_* допускают NULL намеренно (см. комментарий в схеме),
 * чтобы сервис DIRTY мог внедрять некорректные записи для проверки карантина.
 */
@Getter
@Entity
@Table(schema = "wh", name = "stock_movement")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockMovement extends Audited {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "counterparty_warehouse_id")
    private UUID counterpartyWarehouseId;

    @Column(name = "supplier_id")
    private UUID supplierId;

    @Column(name = "movement_type_id", nullable = false)
    private UUID movementTypeId;

    @Setter
    @Column(precision = 14, scale = 3)
    private BigDecimal quantity;

    @Setter
    @Column(name = "unit_price", precision = 14, scale = 4)
    private BigDecimal unitPrice;

    @Column(name = "movement_ts", nullable = false)
    private Instant movementTs;

    @Column(name = "doc_type", length = 20)
    private String docType;

    @Column(name = "doc_id")
    private UUID docId;

    @Column(name = "doc_line_id")
    private UUID docLineId;

    public StockMovement(UUID id, UUID productId, UUID warehouseId, UUID counterpartyWarehouseId, UUID supplierId,
                         UUID movementTypeId, BigDecimal quantity, BigDecimal unitPrice, Instant movementTs,
                         String docType, UUID docId, UUID docLineId) {
        this.id = id;
        this.productId = productId;
        this.warehouseId = warehouseId;
        this.counterpartyWarehouseId = counterpartyWarehouseId;
        this.supplierId = supplierId;
        this.movementTypeId = movementTypeId;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.movementTs = movementTs;
        this.docType = docType;
        this.docId = docId;
        this.docLineId = docLineId;
    }

    /** Полная копия записи под новым id (кроме технических столбцов): для внедрения дубля. */
    public StockMovement copyWithId(UUID newId) {
        return new StockMovement(newId, productId, warehouseId, counterpartyWarehouseId, supplierId, movementTypeId,
                quantity, unitPrice, movementTs, docType, docId, docLineId);
    }
}
