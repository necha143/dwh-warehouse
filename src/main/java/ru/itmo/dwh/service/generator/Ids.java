package ru.itmo.dwh.service.generator;

import java.util.Random;
import java.util.UUID;

/**
 * Идентификаторы UUID (версия 4) из псевдослучайного генератора с фиксированным seed:
 * одинаковый seed и сценарий дают одинаковые id, поэтому данные полностью воспроизводимы.
 */
final class Ids {

    private Ids() {
    }

    static UUID next(Random rnd) {
        long msb = (rnd.nextLong() & 0xFFFFFFFFFFFF0FFFL) | 0x0000000000004000L;
        long lsb = (rnd.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
        return new UUID(msb, lsb);
    }

    /** Стабильный числовой ключ UUID для хэш-функций генератора (популярность товара, наличие на складе). */
    static long key(UUID id) {
        return id.getMostSignificantBits() ^ id.getLeastSignificantBits();
    }
}
