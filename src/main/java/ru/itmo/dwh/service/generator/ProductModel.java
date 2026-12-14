package ru.itmo.dwh.service.generator;

import java.util.UUID;

/** Товар в памяти симулятора: цены, популярность, вместимость склада. */
final class ProductModel {

    final UUID id;
    /** Числовой ключ id для хэш-функций (см. {@link Ids#key(UUID)}). */
    final long key;
    final UUID supplierId;
    double cost;
    double price;
    boolean active;
    /** Популярность (0 = «мёртвый» товар без движений). Распределение с тяжёлым хвостом (Парето). */
    final double weight;
    /** Целевой максимальный запас на складе, шт. */
    final int capacity;
    /** Максимальное количество в одной строке отгрузки. */
    final int maxLine;

    ProductModel(UUID id, UUID supplierId, double cost, double price, boolean active, long seed, double deadShare) {
        this.id = id;
        this.key = Ids.key(id);
        this.supplierId = supplierId;
        this.cost = cost;
        this.price = price;
        this.active = active;
        boolean dead = Hashing.unit(seed, key, 2) < deadShare;
        double u = Hashing.unit(seed, key, 1);
        this.weight = dead ? 0.0 : 1.0 + 99.0 * u * u * u * u;
        this.capacity = (int) (30 + weight * 4);
        this.maxLine = 1 + (int) (weight / 8);
    }
}
