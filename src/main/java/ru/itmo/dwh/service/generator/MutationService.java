package ru.itmo.dwh.service.generator;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import ru.itmo.dwh.config.AppProperties;
import ru.itmo.dwh.entity.Category;
import ru.itmo.dwh.entity.MovementTypes;
import ru.itmo.dwh.entity.Product;
import ru.itmo.dwh.entity.StockMovement;
import ru.itmo.dwh.entity.Supplier;
import ru.itmo.dwh.entity.Warehouse;
import ru.itmo.dwh.repository.CategoryRepository;
import ru.itmo.dwh.repository.ProductRepository;
import ru.itmo.dwh.repository.StockBalanceRepository;
import ru.itmo.dwh.repository.StockMovementRepository;
import ru.itmo.dwh.repository.SupplierRepository;
import ru.itmo.dwh.repository.WarehouseRepository;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Изменение части существующих данных (шаг MUTATE) через JPA: сущности меняются в рамках одной
 * транзакции, Hibernate сам выпускает UPDATE только для изменённых полей (dirty checking), а триггер
 * БД выставляет modified_at, поэтому ETL подхватит изменения инкрементально:
 * цены/названия/категории товаров (новая версия в SCD2-измерении), телефоны поставщиков,
 * название склада (SCD1) и корректировки части свежих движений (цена/количество).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class MutationService {

    private final AppProperties.Generator cfg;
    private final GeneratorState state;
    private final CategoryRepository categories;
    private final SupplierRepository suppliers;
    private final WarehouseRepository warehouses;
    private final ProductRepository products;
    private final StockMovementRepository movements;
    private final StockBalanceRepository balances;
    private final TransactionTemplate tx;

    public void mutate() {
        if (state.get("last_date") == null) {
            throw new IllegalStateException("Нет данных для изменения. Сначала выполните GENERATE_INIT.");
        }
        int run = state.nextRun("mutate_runs");
        Random rnd = new Random(cfg.seed() * 31L + run * 104_729L + 5);
        double pct = cfg.mutatePercent();
        int[] changed = tx.execute(status -> new int[]{
                mutateProducts(rnd, pct),
                mutateSuppliers(rnd, pct),
                mutateWarehouse(rnd),
                correctMovements(rnd, run, pct / 10.0)});
        log.info("MUTATE №{}: изменено товаров={}, поставщиков={}, складов={}, скорректировано движений={}",
                run, changed[0], changed[1], changed[2], changed[3]);
    }

    private int mutateProducts(Random rnd, double pct) {
        List<Product> rows = products.findByActiveTrueAndDeletedFalseOrderByIdAsc();
        List<UUID> categoryIds = categories.findAllByOrderByIdAsc().stream().map(Category::getId).toList();
        if (rows.isEmpty()) {
            return 0;
        }
        Collections.shuffle(rows, rnd);
        int k = Math.min(rows.size(), Math.max(1, (int) Math.ceil(rows.size() * pct / 100.0)));
        for (int i = 0; i < k; i++) {
            Product p = rows.get(i);
            double f = 0.90 + rnd.nextDouble() * 0.25;
            if (rnd.nextDouble() < 0.25 && !p.getName().endsWith(" v2")) {
                p.setName(p.getName() + " v2");
            }
            if (rnd.nextDouble() < 0.10) {
                p.setCategoryId(categoryIds.get(rnd.nextInt(categoryIds.size())));
            }
            p.setUnitCost(PgWriter.money(p.getUnitCost().doubleValue() * f));
            p.setListPrice(PgWriter.money(p.getListPrice().doubleValue() * f));
            p.setActive(rnd.nextDouble() >= 0.03);
        }
        return k;
    }

    private int mutateSuppliers(Random rnd, double pct) {
        List<Supplier> rows = suppliers.findByDeletedFalseOrderByIdAsc();
        if (rows.isEmpty()) {
            return 0;
        }
        Collections.shuffle(rows, rnd);
        int k = Math.min(rows.size(), Math.max(1, (int) Math.ceil(rows.size() * pct / 100.0)));
        for (int i = 0; i < k; i++) {
            Supplier s = rows.get(i);
            s.setPhone(Names.phone(rnd));
            if (rnd.nextDouble() < 0.30 && !s.getName().endsWith(" (ред.)")) {
                s.setName(s.getName() + " (ред.)");
            }
        }
        return k;
    }

    private int mutateWarehouse(Random rnd) {
        List<Warehouse> rows = warehouses.findAllByOrderByIdAsc();
        if (rows.isEmpty()) {
            return 0;
        }
        Warehouse w = rows.get(rnd.nextInt(rows.size()));
        w.setName(w.getName().endsWith(" (РЦ)")
                ? w.getName().substring(0, w.getName().length() - " (РЦ)".length())
                : w.getName() + " (РЦ)");
        return 1;
    }

    /** Корректировка свежих движений: цена и (для поступлений) количество; остатки подправляются на дельту. */
    private int correctMovements(Random rnd, int run, double pct) {
        long total = movements.countCleanRecent();
        if (total == 0) {
            return 0;
        }
        int limit = (int) Math.max(1, Math.round(total * pct / 100.0));
        List<StockMovement> picked = movements.findCorrectionCandidates("mut" + cfg.seed() + "_" + run, limit);
        for (StockMovement m : picked) {
            m.setUnitPrice(PgWriter.money(m.getUnitPrice().doubleValue() * (0.92 + rnd.nextDouble() * 0.16)));
            if (MovementTypes.RECEIPT.equals(m.getMovementTypeId()) && rnd.nextDouble() < 0.30) {
                BigDecimal delta = BigDecimal.valueOf(1 + rnd.nextInt(3)).setScale(3);
                m.setQuantity(m.getQuantity().add(delta));
                balances.addDelta(m.getWarehouseId(), m.getProductId(), delta);
            }
        }
        return picked.size();
    }
}
