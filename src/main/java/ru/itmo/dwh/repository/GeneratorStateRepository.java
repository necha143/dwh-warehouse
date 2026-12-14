package ru.itmo.dwh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.itmo.dwh.entity.GeneratorStateEntry;

public interface GeneratorStateRepository extends JpaRepository<GeneratorStateEntry, String> {
}
