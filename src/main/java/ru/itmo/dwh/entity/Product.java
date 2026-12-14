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

/**
 * Товар. Связи с категорией и поставщиком хранятся как id (без @ManyToOne): объекты не нужно подгружать.
 */
@Getter
@Entity
@Table(schema = "wh", name = "product")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Product extends Audited {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(nullable = false, length = 30)
    private String sku;

    @Setter
    @Column(nullable = false)
    private String name;

    @Setter
    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "primary_supplier_id", nullable = false)
    private UUID primarySupplierId;

    @Column(nullable = false, length = 10)
    private String unit = "шт";

    @Setter
    @Column(name = "unit_cost", nullable = false, precision = 14, scale = 4)
    private BigDecimal unitCost;

    @Setter
    @Column(name = "list_price", nullable = false, precision = 14, scale = 4)
    private BigDecimal listPrice;

    @Setter
    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted;

    public Product(UUID id, String sku, String name, UUID categoryId, UUID primarySupplierId, BigDecimal unitCost, BigDecimal listPrice) {
        this.id = id;
        this.sku = sku;
        this.name = name;
        this.categoryId = categoryId;
        this.primarySupplierId = primarySupplierId;
        this.unitCost = unitCost;
        this.listPrice = listPrice;
    }
}
