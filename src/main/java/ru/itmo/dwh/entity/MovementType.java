package ru.itmo.dwh.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Справочник типов движений (только чтение). direction: +1 приход, -1 расход. Идентификаторы: {@link MovementTypes}. */
@Getter
@Entity
@Table(schema = "wh", name = "movement_type")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MovementType {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(nullable = false)
    private String code;

    @Column(nullable = false)
    private Short direction;
}
