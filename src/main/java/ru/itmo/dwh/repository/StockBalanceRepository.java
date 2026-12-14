package ru.itmo.dwh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.itmo.dwh.entity.StockBalance;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface StockBalanceRepository extends JpaRepository<StockBalance, UUID> {

    /** Корректировка остатка на дельту (триггер БД обновит updated_at). */
    @Modifying
    @Query("update StockBalance b set b.quantityOnHand = b.quantityOnHand + :delta "
            + "where b.warehouseId = :warehouseId and b.productId = :productId")
    int addDelta(@Param("warehouseId") UUID warehouseId, @Param("productId") UUID productId,
                 @Param("delta") BigDecimal delta);

    /** Остатки по складам: [warehouseId, сумма]. */
    @Query("select b.warehouseId, sum(b.quantityOnHand) from StockBalance b group by b.warehouseId")
    List<Object[]> sumByWarehouse();
}
