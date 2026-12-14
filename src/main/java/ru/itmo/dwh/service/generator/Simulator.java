package ru.itmo.dwh.service.generator;

import ru.itmo.dwh.entity.MovementTypes;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Симуляция работы склада по дням. Держит в памяти остатки по (склад, товар),
 * поэтому отгрузки никогда не превышают остаток: данные логически согласованы.
 * Весь «случайный» выбор идёт через Random с фиксированным seed, а доступность
 * товара на складе и его популярность вычисляются хэшем от seed, так что результат воспроизводим.
 */
final class Simulator {

    private static final double[] MONTH_FACTOR = {0.85, 0.80, 0.95, 1.00, 1.00, 0.95, 0.90, 0.95, 1.05, 1.15, 1.35, 1.50};
    private static final double PRICE_DRIFT_SHARE = 0.03;

    private final Random rnd;
    private final PgWriter w;
    private final Consumer<List<ProductModel>> priceSink;

    final List<ProductModel> products;
    final UUID[] warehouseIds;
    final UUID[] supplierIds;
    private final Map<UUID, Integer> productIndex = new HashMap<>();
    private final Map<UUID, Integer> warehouseIndex = new HashMap<>();
    private final Map<UUID, int[]> bySupplier = new HashMap<>();

    private final long[][] stock;
    private final boolean[][] stocked;
    private final boolean[][] touched;

    private double[] cdf;
    private double totalWeight;

    Simulator(long seed, Random rnd, PgWriter w, Consumer<List<ProductModel>> priceSink,
              List<ProductModel> products, UUID[] warehouseIds, UUID[] supplierIds) {
        this.rnd = rnd;
        this.w = w;
        this.priceSink = priceSink;
        this.products = products;
        this.warehouseIds = warehouseIds;
        this.supplierIds = supplierIds;
        int p = products.size();
        int wn = warehouseIds.length;
        this.stock = new long[wn][p];
        this.stocked = new boolean[wn][p];
        this.touched = new boolean[wn][p];
        for (int i = 0; i < p; i++) {
            productIndex.put(products.get(i).id, i);
        }
        for (int j = 0; j < wn; j++) {
            warehouseIndex.put(warehouseIds[j], j);
        }
        for (int i = 0; i < p; i++) {
            ProductModel pm = products.get(i);
            for (int j = 0; j < wn; j++) {
                stocked[j][i] = Hashing.unit(seed, pm.key, 1000 + Ids.key(warehouseIds[j])) < 0.55
                        || Math.floorMod(pm.key, (long) wn) == j;
            }
        }
        buildSampling();
    }

    /** Загружает текущий остаток из OLTP (для инкрементальных запусков). */
    void setStock(UUID warehouseId, UUID productId, long qty) {
        Integer j = warehouseIndex.get(warehouseId);
        Integer i = productIndex.get(productId);
        if (i != null && j != null) {
            stock[j][i] = qty;
        }
    }

    private void buildSampling() {
        bySupplier.clear();
        Map<UUID, List<Integer>> tmp = new HashMap<>();
        cdf = new double[products.size()];
        double acc = 0;
        for (int i = 0; i < products.size(); i++) {
            ProductModel p = products.get(i);
            if (p.active && p.weight > 0) {
                acc += p.weight;
                tmp.computeIfAbsent(p.supplierId, k -> new ArrayList<>()).add(i);
            }
            cdf[i] = acc;
        }
        totalWeight = acc;
        for (Map.Entry<UUID, List<Integer>> e : tmp.entrySet()) {
            bySupplier.put(e.getKey(), e.getValue().stream().mapToInt(Integer::intValue).toArray());
        }
    }

    /** Выбор товара пропорционально популярности (бинарный поиск по накопленным весам). */
    private int sampleProduct() {
        double x = rnd.nextDouble() * totalWeight;
        int idx = Arrays.binarySearch(cdf, x);
        if (idx < 0) {
            idx = -idx - 1;
        }
        return Math.min(idx, cdf.length - 1);
    }

    // факторы нагрузки

    static double loadFactor(LocalDate d) {
        double weekday = switch (d.getDayOfWeek()) {
            case SATURDAY -> 0.7;
            case SUNDAY -> 0.3;
            default -> 1.1;
        };
        return MONTH_FACTOR[d.getMonthValue() - 1] * weekday;
    }

    // начальное поступление

    /** Стартовое поступление: приходует запас на склады. only == null: все товары, иначе только отмеченные. */
    int openingReceipts(LocalDate day, boolean[] only) {
        int rows = 0;
        int seq = 0;
        for (UUID supplierId : supplierIds) {
            int[] cand = bySupplier.get(supplierId);
            if (cand == null) {
                continue;
            }
            for (int wi = 0; wi < warehouseIds.length; wi++) {
                List<Integer> lines = new ArrayList<>();
                for (int pi : cand) {
                    if ((only == null || only[pi]) && stocked[wi][pi]) {
                        lines.add(pi);
                    }
                }
                for (int from = 0; from < lines.size(); from += 60) {
                    List<Integer> chunk = lines.subList(from, Math.min(from + 60, lines.size()));
                    LocalDateTime ts = day.atTime(6, 0, 0).plusSeconds(seq++);
                    UUID rid = w.newReceipt(supplierId, warehouseIds[wi], ts);
                    int k = 0;
                    for (int pi : chunk) {
                        ProductModel p = products.get(pi);
                        long q = Math.max(1, (long) (p.capacity * (0.5 + 0.5 * rnd.nextDouble())));
                        BigDecimal price = PgWriter.money(p.cost);
                        BigDecimal qty = PgWriter.qty(q);
                        UUID lid = w.newReceiptItem(rid, p.id, qty, price);
                        w.newMovement(p.id, warehouseIds[wi], null, supplierId, MovementTypes.RECEIPT, qty, price,
                                ts.plusSeconds(k++), "RECEIPT", rid, lid);
                        stock[wi][pi] += q;
                        touched[wi][pi] = true;
                        rows++;
                    }
                }
            }
        }
        return rows;
    }

    // один день работы

    /** Моделирует один рабочий день. Возвращает фактическое число строк движений. */
    int simulateDay(LocalDate day, int quota) {
        if (quota <= 0) {
            return 0;
        }
        int receiptQuota = day.getDayOfWeek() == DayOfWeek.SUNDAY ? 0 : (int) Math.round(quota * 0.36);
        int shipQuota = (int) Math.round(quota * 0.54);
        int transferQuota = (int) Math.round(quota * 0.10);
        int rows = 0;
        rows += receipts(day, receiptQuota);
        rows += shipments(day, shipQuota);
        rows += transfers(day, transferQuota);
        return rows;
    }

    private int receipts(LocalDate day, int quota) {
        int rows = 0;
        int attempts = 0;
        while (rows < quota && attempts++ < quota * 6 + 50) {
            UUID supplierId = supplierIds[rnd.nextInt(supplierIds.length)];
            int[] cand = bySupplier.get(supplierId);
            if (cand == null || cand.length == 0) {
                continue;
            }
            int wi = rnd.nextInt(warehouseIds.length);
            int lines = 1 + rnd.nextInt(8);
            List<long[]> picked = new ArrayList<>();
            Set<Integer> used = new HashSet<>();
            for (int k = 0; k < lines * 8 && picked.size() < lines; k++) {
                int pi = cand[rnd.nextInt(cand.length)];
                ProductModel p = products.get(pi);
                if (!stocked[wi][pi] || used.contains(pi) || stock[wi][pi] >= p.capacity * 0.6) {
                    continue;
                }
                long q = p.capacity - stock[wi][pi] + rnd.nextInt(1 + p.capacity / 10);
                picked.add(new long[]{pi, q});
                used.add(pi);
            }
            if (picked.isEmpty()) {
                continue;
            }
            LocalDateTime ts = day.atTime(8 + rnd.nextInt(6), rnd.nextInt(60), rnd.nextInt(60));
            UUID rid = w.newReceipt(supplierId, warehouseIds[wi], ts);
            int k = 0;
            for (long[] pk : picked) {
                int pi = (int) pk[0];
                ProductModel p = products.get(pi);
                BigDecimal price = PgWriter.money(p.cost * (0.98 + rnd.nextDouble() * 0.04));
                BigDecimal qty = PgWriter.qty(pk[1]);
                UUID lid = w.newReceiptItem(rid, p.id, qty, price);
                w.newMovement(p.id, warehouseIds[wi], null, supplierId, MovementTypes.RECEIPT, qty, price,
                        ts.plusSeconds(k++ * 5L), "RECEIPT", rid, lid);
                stock[wi][pi] += pk[1];
                touched[wi][pi] = true;
                rows++;
            }
        }
        return rows;
    }

    private int shipments(LocalDate day, int quota) {
        int rows = 0;
        int attempts = 0;
        while (rows < quota && attempts++ < quota * 6 + 50) {
            int wi = rnd.nextInt(warehouseIds.length);
            int lines = 1 + rnd.nextInt(6);
            List<long[]> picked = new ArrayList<>();
            Set<Integer> used = new HashSet<>();
            for (int k = 0; k < lines * 6 && picked.size() < lines; k++) {
                int pi = sampleProduct();
                ProductModel p = products.get(pi);
                if (!stocked[wi][pi] || used.contains(pi) || stock[wi][pi] <= 0 || !p.active || p.weight == 0) {
                    continue;
                }
                long q = 1 + rnd.nextInt((int) Math.min(stock[wi][pi], p.maxLine));
                picked.add(new long[]{pi, q});
                used.add(pi);
            }
            if (picked.isEmpty()) {
                continue;
            }
            LocalDateTime ts = day.atTime(9 + rnd.nextInt(10), rnd.nextInt(60), rnd.nextInt(60));
            UUID sid = w.newShipment(warehouseIds[wi], Names.customer(rnd), ts);
            int k = 0;
            for (long[] pk : picked) {
                int pi = (int) pk[0];
                ProductModel p = products.get(pi);
                double discount = rnd.nextDouble() < 0.6 ? 0.0 : 0.02 * (1 + rnd.nextInt(5));
                BigDecimal price = PgWriter.money(p.price * (1.0 - discount));
                BigDecimal qty = PgWriter.qty(pk[1]);
                UUID lid = w.newShipmentItem(sid, p.id, qty, price);
                w.newMovement(p.id, warehouseIds[wi], null, null, MovementTypes.SHIPMENT, qty, price,
                        ts.plusSeconds(k++ * 7L), "SHIPMENT", sid, lid);
                stock[wi][pi] -= pk[1];
                touched[wi][pi] = true;
                rows++;
            }
        }
        return rows;
    }

    private int transfers(LocalDate day, int quota) {
        if (warehouseIds.length < 2) {
            return 0;
        }
        int rows = 0;
        int attempts = 0;
        while (rows < quota && attempts++ < quota * 4 + 50) {
            int from = rnd.nextInt(warehouseIds.length);
            int to = rnd.nextInt(warehouseIds.length - 1);
            if (to >= from) {
                to++;
            }
            int lines = 1 + rnd.nextInt(4);
            List<long[]> picked = new ArrayList<>();
            Set<Integer> used = new HashSet<>();
            for (int k = 0; k < lines * 6 && picked.size() < lines; k++) {
                int pi = sampleProduct();
                ProductModel p = products.get(pi);
                if (!stocked[from][pi] || !stocked[to][pi] || used.contains(pi) || stock[from][pi] < 6
                        || !p.active || p.weight == 0) {
                    continue;
                }
                long q = 1 + rnd.nextInt((int) Math.max(1, stock[from][pi] / 3));
                picked.add(new long[]{pi, q});
                used.add(pi);
            }
            if (picked.isEmpty()) {
                continue;
            }
            LocalDateTime ts = day.atTime(10 + rnd.nextInt(8), rnd.nextInt(60), rnd.nextInt(60));
            UUID tid = w.newTransfer(warehouseIds[from], warehouseIds[to], ts);
            int k = 0;
            for (long[] pk : picked) {
                int pi = (int) pk[0];
                ProductModel p = products.get(pi);
                BigDecimal price = PgWriter.money(p.cost);
                BigDecimal qty = PgWriter.qty(pk[1]);
                UUID lid = w.newTransferItem(tid, p.id, qty);
                w.newMovement(p.id, warehouseIds[from], warehouseIds[to], null, MovementTypes.TRANSFER_OUT, qty, price,
                        ts.plusSeconds(k * 10L), "TRANSFER", tid, lid);
                w.newMovement(p.id, warehouseIds[to], warehouseIds[from], null, MovementTypes.TRANSFER_IN, qty, price,
                        ts.plusSeconds(k * 10L + 1), "TRANSFER", tid, lid);
                k++;
                stock[from][pi] -= pk[1];
                stock[to][pi] += pk[1];
                touched[from][pi] = true;
                touched[to][pi] = true;
                rows += 2;
            }
        }
        return rows;
    }

    // цены и остатки

    /** Раз в месяц у части товаров меняется цена (UPDATE в OLTP -> сработает триггер modified_at). */
    void driftPrices() {
        int n = Math.max(1, (int) Math.round(products.size() * PRICE_DRIFT_SHARE));
        List<ProductModel> changed = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ProductModel p = products.get(rnd.nextInt(products.size()));
            if (!p.active) {
                continue;
            }
            double f = 0.94 + rnd.nextDouble() * 0.15;
            p.cost = Math.round(p.cost * f * 100) / 100.0;
            p.price = Math.round(p.price * f * 100) / 100.0;
            changed.add(p);
        }
        priceSink.accept(changed);
    }

    /** Остаток пары (склад, товар), изменившийся за время симуляции. */
    record Touched(UUID warehouseId, UUID productId, long quantity) {
    }

    /** Возвращает все затронутые пары (склад, товар) с итоговым остатком и сбрасывает отметки. */
    List<Touched> drainTouchedBalances() {
        List<Touched> result = new ArrayList<>();
        for (int wi = 0; wi < warehouseIds.length; wi++) {
            for (int pi = 0; pi < products.size(); pi++) {
                if (touched[wi][pi]) {
                    result.add(new Touched(warehouseIds[wi], products.get(pi).id, stock[wi][pi]));
                    touched[wi][pi] = false;
                }
            }
        }
        return result;
    }

    /** Помечает товары по id (для стартового поступления новых товаров). */
    boolean[] markProducts(Set<UUID> ids) {
        boolean[] m = new boolean[products.size()];
        for (UUID id : ids) {
            Integer i = productIndex.get(id);
            if (i != null) {
                m[i] = true;
            }
        }
        return m;
    }
}
