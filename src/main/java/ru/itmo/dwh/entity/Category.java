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
@Table(schema = "wh", name = "category")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Category extends Audited {

    @Id
    @Column(name = "id")
    private UUID id;

    @Setter
    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted;

    public Category(UUID id, String name) {
        this.id = id;
        this.name = name;
    }
    
}
