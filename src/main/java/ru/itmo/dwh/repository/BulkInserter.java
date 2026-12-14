package ru.itmo.dwh.repository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Вставка новых сущностей с заранее присвоенными id (генератор задаёт UUID сам, чтобы данные были воспроизводимы).
 * {@code repository.save()} для сущности с непустым id делает лишний SELECT (merge), {@code persist} его не делает.
 * Вся пачка пишется в одной транзакции, Hibernate группирует INSERT (hibernate.jdbc.batch_size).
 */
@Component
@RequiredArgsConstructor
public class BulkInserter {

    private final EntityManager em;
    private final TransactionTemplate tx;

    public <T> List<T> insertAll(List<T> entities) {
        tx.executeWithoutResult(status -> entities.forEach(em::persist));
        return entities;
    }
}
