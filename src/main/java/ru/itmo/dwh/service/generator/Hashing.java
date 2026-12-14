package ru.itmo.dwh.service.generator;

/** Детерминированные «случайные» числа от (seed, a, b): не зависят от порядка вызовов и запусков. */
final class Hashing {

    private Hashing() {
    }

    static long mix(long x) {
        x += 0x9E3779B97F4A7C15L;
        x = (x ^ (x >>> 30)) * 0xBF58476D1CE4E5B9L;
        x = (x ^ (x >>> 27)) * 0x94D049BB133111EBL;
        return x ^ (x >>> 31);
    }

    /** Число из [0, 1), одинаковое для одинаковых (seed, a, b). */
    static double unit(long seed, long a, long b) {
        long h = mix(seed ^ mix(a * 1_000_003L + b));
        return (h >>> 11) * (1.0 / (1L << 53));
    }
}
