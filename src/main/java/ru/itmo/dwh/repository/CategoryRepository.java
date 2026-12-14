package ru.itmo.dwh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.itmo.dwh.entity.Category;

import java.util.List;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID> {

    List<Category> findAllByOrderByIdAsc();
}
