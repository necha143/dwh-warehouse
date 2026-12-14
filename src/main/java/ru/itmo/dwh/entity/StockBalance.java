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
import java.util.UUID;

/** Текущий остаток товара на складе (OLTP-состояние, источник для сверки с витриной остатков). */
@Getter
@Entity
@Table(schema = "wh", name = "stock_balance")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockBalance extends Audited {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Setter
    @Column(name = "quantity_on_hand", nullable = false, precision = 14, scale = 3)
    private BigDecimal quantityOnHand;

    public StockBalance(UUID id, UUID warehouseId, UUID productId, BigDecimal quantityOnHand) {
        this.id = id;
        this.warehouseId = warehouseId;
        this.productId = productId;
        this.quantityOnHand = quantityOnHand;
    }
}
