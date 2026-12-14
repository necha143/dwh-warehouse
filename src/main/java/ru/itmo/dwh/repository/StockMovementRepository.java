package ru.itmo.dwh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.itmo.dwh.entity.StockMovement;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface StockMovementRepository extends JpaRepository<StockMovement, UUID> {

    /** Условие отбора «чистых» свежих движений для корректировок (MUTATE): не внедрённых шагом DIRTY. */
    String CLEAN_RECENT = "FROM wh.stock_movement m WHERE m.movement_ts < '2090-01-01' "
            + "AND m.movement_ts >= (SELECT max(movement_ts) FROM wh.stock_movement WHERE movement_ts < '2090-01-01') - interval '30 days' "
            + "AND m.quantity > 0 AND m.unit_price >= 0 "
            + "AND m.id NOT IN (SELECT movement_id FROM wh.generator_dirty)";

    @Query(nativeQuery = true, value = "SELECT count(*) " + CLEAN_RECENT)
    long countCleanRecent();

    /** Детерминированная «случайная» выборка: сортировка по md5(id || соль), соль зависит от seed и номера запуска. */
    @Query(nativeQuery = true, value = "SELECT m.* " + CLEAN_RECENT
            + " ORDER BY md5(CAST(m.id AS text) || :salt) LIMIT :lim")
    List<StockMovement> findCorrectionCandidates(@Param("salt") String salt, @Param("lim") int limit);

    /** Строка-образец для дубля: свежее движение приход/расход, не внедрённое генератором как «грязное». */
    @Query(nativeQuery = true, value = "SELECT m.* FROM wh.stock_movement m "
            + "WHERE m.movement_ts >= :from AND m.movement_ts < '2090-01-01' "
            + "AND m.movement_type_id IN ('00000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000002') "
            + "AND m.quantity > 0 AND m.id NOT IN (SELECT movement_id FROM wh.generator_dirty) "
            + "ORDER BY m.movement_ts DESC, m.id DESC LIMIT 1 OFFSET :off")
    List<StockMovement> findDuplicateTemplate(@Param("from") Instant from, @Param("off") int offset);

    /** Для сверки с DWH: строки, изменённые не позже водяного знака ETL. */
    @Query("select count(m) from StockMovement m where coalesce(m.updatedAt, m.createdAt) <= :ts")
    long countChangedUntil(@Param("ts") Instant ts);

    /** [warehouseId, сумма количества со знаком] без отклонённых в карантин. */
    @Query("select m.warehouseId, sum(m.quantity * t.direction) from StockMovement m, MovementType t "
            + "where t.id = m.movementTypeId and coalesce(m.updatedAt, m.createdAt) <= :ts and m.id not in :rejected "
            + "group by m.warehouseId")
    List<Object[]> signedQuantityByWarehouse(@Param("ts") Instant ts, @Param("rejected") Collection<UUID> rejected);

    /** [warehouseId, сумма количество x цена] без отклонённых в карантин. */
    @Query("select m.warehouseId, sum(m.quantity * m.unitPrice) from StockMovement m "
            + "where coalesce(m.updatedAt, m.createdAt) <= :ts and m.id not in :rejected group by m.warehouseId")
    List<Object[]> amountByWarehouse(@Param("ts") Instant ts, @Param("rejected") Collection<UUID> rejected);
}
