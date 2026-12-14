package ru.itmo.dwh.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Служебное состояние генератора (номера запусков, последняя дата). Таблица wh.generator_state. */
@Getter
@Entity
@Table(schema = "wh", name = "generator_state")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class GeneratorStateEntry {

    @Id
    @Column(name = "key", length = 50)
    private String stateKey;

    @Column(name = "value", nullable = false, length = 200)
    private String stateValue;
}
