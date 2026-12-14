package ru.itmo.dwh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.itmo.dwh.entity.GeneratorDirty;

import java.util.UUID;

public interface GeneratorDirtyRepository extends JpaRepository<GeneratorDirty, UUID> {
}
