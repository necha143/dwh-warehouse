package ru.itmo.dwh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.itmo.dwh.entity.Product;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    List<Product> findByDeletedFalseOrderByIdAsc();

    List<Product> findByActiveTrueAndDeletedFalseOrderByIdAsc();

    /** Для сверки с DWH: товары, изменённые не позже водяного знака ETL. */
    @Query("select count(p) from Product p where coalesce(p.updatedAt, p.createdAt) <= :ts")
    long countChangedUntil(@Param("ts") Instant ts);
}
