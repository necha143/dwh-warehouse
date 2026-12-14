package ru.itmo.dwh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.itmo.dwh.entity.Supplier;

import java.util.List;
import java.util.UUID;

public interface SupplierRepository extends JpaRepository<Supplier, UUID> {

    List<Supplier> findAllByOrderByIdAsc();

    /** Рабочие (активные и не удалённые) поставщики. */
    List<Supplier> findByActiveTrueAndDeletedFalseOrderByIdAsc();

    List<Supplier> findByDeletedFalseOrderByIdAsc();
}
