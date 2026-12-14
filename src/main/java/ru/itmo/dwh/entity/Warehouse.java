package ru.itmo.dwh.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

@Getter
@Entity
@Table(schema = "wh", name = "warehouse")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Warehouse extends Audited {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(nullable = false, length = 20)
    private String code;

    @Setter
    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false, length = 100)
    private String city;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted;

    public Warehouse(UUID id, String code, String name, String city) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.city = city;
    }
}
