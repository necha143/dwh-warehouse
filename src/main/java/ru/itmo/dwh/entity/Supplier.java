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
@Table(schema = "wh", name = "supplier")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Supplier extends Audited {

    @Id
    @Column(name = "id")
    private UUID id;

    @Setter
    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false, length = 60)
    private String country;

    @Setter
    @Column(length = 40)
    private String phone;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted;

    public Supplier(UUID id, String name, String country, String phone) {
        this.id = id;
        this.name = name;
        this.country = country;
        this.phone = phone;
    }
}
