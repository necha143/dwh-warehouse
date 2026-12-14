package ru.itmo.dwh.service.generator;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import ru.itmo.dwh.config.AppProperties;
import ru.itmo.dwh.entity.Category;
import ru.itmo.dwh.entity.Product;
import ru.itmo.dwh.entity.StockBalance;
import ru.itmo.dwh.entity.Supplier;
import ru.itmo.dwh.entity.Warehouse;
import ru.itmo.dwh.jdbc.PgDb;
import ru.itmo.dwh.repository.BulkInserter;
import ru.itmo.dwh.repository.CategoryRepository;
import ru.itmo.dwh.repository.ProductRepository;
import ru.itmo.dwh.repository.StockBalanceRepository;
import ru.itmo.dwh.repository.SupplierRepository;
import ru.itmo.dwh.repository.WarehouseRepository;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Генератор суррогатных данных склада: первичная история и инкрементальные порции.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class GeneratorService {

    private final PgDb pg;
    private final AppProperties.Generator cfg;
    private final GeneratorState state;
    private final CategoryRepository categories;
    private final SupplierRepository suppliers;
    private final WarehouseRepository warehouses;
    private final ProductRepository products;
    private final StockBalanceRepository balances;
    private final BulkInserter inserter;
    private final TransactionTemplate tx;

    /**
     * Первичная генерация: справочники и история работы склада за период start-date..end-date.
     */
    public void init() {
        if (products.count() > 0) {
            throw new IllegalStateException("В OLTP уже есть данные. Для первичной генерации выполните шаг RESET "
                    + "(или RESET_OLTP) перед GENERATE_INIT.");
        }
        long t0 = System.currentTimeMillis();
        Random rnd = new Random(cfg.seed());
        log.info("Генерация справочников: категорий={}, поставщиков={}, складов={}, товаров={}, seed={}",
                cfg.categories(), cfg.suppliers(), cfg.warehouses(), cfg.products(), cfg.seed());

        insertCategories(cfg.categories(), rnd);
        insertSuppliers(cfg.suppliers(), rnd);
        insertWarehouses(cfg.warehouses(), rnd);
        insertProducts(cfg.products(), rnd);

        try (PgWriter writer = new PgWriter(pg.connection(), cfg.batchSize(), rnd)) {
            Simulator sim = buildSimulator(rnd, writer);
            LocalDate start = cfg.startDate();
            int days = (int) ChronoUnit.DAYS.between(start, cfg.endDate()) + 1;
            if (days < 1) {
                throw new IllegalStateException("app.generator.end-date раньше start-date");
            }
            int opening = sim.openingReceipts(start, null);
            log.info("Стартовое поступление: {} строк движений", opening);
            runDays(sim, writer, start, days, Math.max(0, cfg.targetMovements() - opening), false);
            long pairs = saveBalances(sim, rnd);
            state.put("last_date", cfg.endDate().toString());
            state.put("increment_runs", "0");
            log.info("Остатки записаны для {} пар (склад, товар)", pairs);
        }
        logTotals(t0);
    }

    /**
     * Очередная порция: новые товары и поставщики + increment-days дней работы склада.
     */
    public void increment() {
        String last = state.get("last_date");
        if (last == null) {
            throw new IllegalStateException("Нет данных для продолжения. Сначала выполните GENERATE_INIT.");
        }
        long t0 = System.currentTimeMillis();
        int run = state.nextRun("increment_runs");
        Random rnd = new Random(cfg.seed() * 1_000_003L + run * 7_919L + 17);
        LocalDate first = LocalDate.parse(last).plusDays(1);
        log.info("Порция №{}: даты {} .. {}, seed={}", run, first, first.plusDays(cfg.incrementDays() - 1), cfg.seed());

        Set<UUID> newProductIds = new HashSet<>();
        if (cfg.incrementNewSuppliers() > 0) {
            insertSuppliers(cfg.incrementNewSuppliers(), rnd);
        }
        if (cfg.incrementNewProducts() > 0) {
            for (Product p : insertProducts(cfg.incrementNewProducts(), rnd)) {
                newProductIds.add(p.getId());
            }
        }

        try (PgWriter writer = new PgWriter(pg.connection(), cfg.batchSize(), rnd)) {
            Simulator sim = buildSimulator(rnd, writer);
            for (StockBalance b : balances.findAll()) {
                sim.setStock(b.getWarehouseId(), b.getProductId(), b.getQuantityOnHand().longValue());
            }
            int opening = 0;
            if (!newProductIds.isEmpty()) {
                opening = sim.openingReceipts(first, sim.markProducts(newProductIds));
                log.info("Стартовое поступление новых товаров: {} строк", opening);
            }
            long target = (long) cfg.incrementDays() * cfg.incrementMovementsPerDay();
            runDays(sim, writer, first, cfg.incrementDays(), Math.max(0, target - opening), true);
            long pairs = saveBalances(sim, rnd);
            state.put("last_date", first.plusDays(cfg.incrementDays() - 1).toString());
            log.info("Остатки обновлены для {} пар (склад, товар)", pairs);
        }
        logTotals(t0);
    }

    private void runDays(Simulator sim, PgWriter writer, LocalDate first, int days, long targetRows, boolean driftOnFirstOfMonth) {
        double[] f = new double[days];
        double sumF = 0;
        for (int i = 0; i < days; i++) {
            f[i] = Simulator.loadFactor(first.plusDays(i));
            sumF += f[i];
        }
        long remaining = targetRows;
        double remainingF = sumF;
        long written = 0;
        for (int i = 0; i < days; i++) {
            LocalDate day = first.plusDays(i);
            // Месячная смена цен: не в самый первый день периода при первичной генерации
            if (day.getDayOfMonth() == 1 && (i > 0 || driftOnFirstOfMonth)) {
                sim.driftPrices();
            }
            int quota = (int) Math.round(remaining * f[i] / remainingF);
            int rows = sim.simulateDay(day, quota);
            remaining -= rows;
            remainingF -= f[i];
            written += rows;
            if ((i + 1) % 60 == 0 || i == days - 1) {
                log.info("День {}/{} ({}): сгенерировано движений за период {}", i + 1, days, day, written);
            }
        }
        writer.flush();
    }

    private Simulator buildSimulator(Random rnd, PgWriter writer) {
        List<ProductModel> models = products.findByDeletedFalseOrderByIdAsc().stream().map(this::toModel).toList();
        UUID[] whIds = warehouses.findByActiveTrueAndDeletedFalseOrderByIdAsc().stream()
                .map(Warehouse::getId).toArray(UUID[]::new);
        UUID[] supplierIds = suppliers.findByActiveTrueAndDeletedFalseOrderByIdAsc().stream()
                .map(Supplier::getId).toArray(UUID[]::new);
        if (models.isEmpty() || whIds.length == 0 || supplierIds.length == 0) {
            throw new IllegalStateException("Справочники пусты: нечего симулировать");
        }
        return new Simulator(cfg.seed(), rnd, writer, changed -> applyPrices(writer, changed), models, whIds, supplierIds);
    }

    private ProductModel toModel(Product p) {
        return new ProductModel(p.getId(), p.getPrimarySupplierId(), p.getUnitCost().doubleValue(),
                p.getListPrice().doubleValue(), p.isActive(), cfg.seed(), cfg.deadProductShare());
    }

    /**
     * Месячный дрейф цен: UPDATE товаров через JPA (триггер БД выставит updated_at).
     */
    private void applyPrices(PgWriter writer, List<ProductModel> changed) {
        writer.flush(); // сначала записываем накопленные движения: порядок событий в БД = порядок симуляции
        if (changed.isEmpty()) {
            return;
        }
        Map<UUID, ProductModel> byId = new HashMap<>();
        for (ProductModel m : changed) {
            byId.put(m.id, m);
        }
        tx.executeWithoutResult(status -> {
            for (Product p : products.findAllById(byId.keySet())) {
                ProductModel m = byId.get(p.getId());
                p.setUnitCost(PgWriter.money(m.cost));
                p.setListPrice(PgWriter.money(m.price));
            }
        });
    }

    /**
     * Сохраняет остатки затронутых пар (склад, товар): новые строки вставляются, существующие обновляются.
     */
    private long saveBalances(Simulator sim, Random rnd) {
        List<Simulator.Touched> touched = sim.drainTouchedBalances();
        tx.executeWithoutResult(status -> {
            Map<String, StockBalance> existing = new HashMap<>();
            for (StockBalance b : balances.findAll()) {
                existing.put(b.getWarehouseId() + ":" + b.getProductId(), b);
            }
            List<StockBalance> created = new ArrayList<>();
            for (Simulator.Touched t : touched) {
                StockBalance b = existing.get(t.warehouseId() + ":" + t.productId());
                if (b != null) {
                    b.setQuantityOnHand(PgWriter.qty(t.quantity()));
                } else {
                    created.add(new StockBalance(Ids.next(rnd), t.warehouseId(), t.productId(), PgWriter.qty(t.quantity())));
                }
            }
            inserter.insertAll(created);
        });
        return touched.size();
    }

    private void logTotals(long t0) {
        log.info("Готово за {} с. В OLTP: товаров={}, движений={}, поступлений={}, отгрузок={}, перемещений={}",
                (System.currentTimeMillis() - t0) / 1000,
                products.count(),
                pg.queryLong("SELECT count(*) FROM wh.stock_movement"),
                pg.queryLong("SELECT count(*) FROM wh.receipt"),
                pg.queryLong("SELECT count(*) FROM wh.shipment"),
                pg.queryLong("SELECT count(*) FROM wh.transfer"));
    }

    private void insertCategories(int count, Random rnd) {
        long base = categories.count();
        List<Category> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new Category(Ids.next(rnd), Names.categoryName((int) base + i)));
        }
        inserter.insertAll(list);
    }

    private void insertSuppliers(int count, Random rnd) {
        long base = suppliers.count();
        List<Supplier> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new Supplier(Ids.next(rnd), Names.supplierName((int) base + i), Names.country(rnd), Names.phone(rnd)));
        }
        inserter.insertAll(list);
    }

    private void insertWarehouses(int count, Random rnd) {
        long base = warehouses.count();
        List<Warehouse> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new Warehouse(Ids.next(rnd), String.format("WH-%02d", base + i + 1),
                    Names.warehouseName((int) base + i), Names.city((int) base + i)));
        }
        inserter.insertAll(list);
    }

    /**
     * Создаёт товары и возвращает сохранённые сущности.
     */
    private List<Product> insertProducts(int count, Random rnd) {
        long base = products.count();
        List<UUID> categoryIds = categories.findAllByOrderByIdAsc().stream().map(Category::getId).toList();
        List<UUID> supplierIds = suppliers.findAllByOrderByIdAsc().stream().map(Supplier::getId).toList();
        List<Product> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            long serial = base + i + 1;
            int catIdx = rnd.nextInt(categoryIds.size());
            UUID supplierId = supplierIds.get(rnd.nextInt(supplierIds.size()));
            double baseCost = 200 * Math.exp(Hashing.unit(cfg.seed(), catIdx, 5) * 5);
            double cost = Math.round(baseCost * (0.5 + rnd.nextDouble() * 1.5) * 100) / 100.0;
            double price = Math.round(cost * (1.15 + rnd.nextDouble() * 0.40) * 100) / 100.0;
            list.add(new Product(Ids.next(rnd), String.format("SKU-%06d", serial),
                    Names.productName(catIdx, rnd, (int) serial), categoryIds.get(catIdx), supplierId,
                    PgWriter.money(cost), PgWriter.money(price)));
        }
        return inserter.insertAll(list);
    }
    
}
