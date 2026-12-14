package ru.itmo.dwh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.itmo.dwh.entity.Warehouse;

import java.util.List;
import java.util.UUID;

public interface WarehouseRepository extends JpaRepository<Warehouse, UUID> {

    List<Warehouse> findAllByOrderByIdAsc();

    List<Warehouse> findByActiveTrueAndDeletedFalseOrderByIdAsc();
}
