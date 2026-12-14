package ru.itmo.dwh.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Журнал внедрённых «грязных» движений (шаг DIRTY). */
@Entity
@Table(schema = "wh", name = "generator_dirty")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class GeneratorDirty {

    @Id
    @Column(name = "movement_id")
    private UUID movementId;

    @Column(nullable = false, length = 40)
    private String kind;
}
