package ru.itmo.dwh.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.itmo.dwh.jdbc.ChDb;
import ru.itmo.dwh.repository.ProductRepository;
import ru.itmo.dwh.repository.StockBalanceRepository;
import ru.itmo.dwh.repository.StockMovementRepository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Проверки по обязательным сценариям испытаний: отсутствие дублей, сверка ключевых агрегатов
 * между источником (PostgreSQL), DWH и витринами, содержимое карантина и журнала ETL.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class CheckService {

    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    private final ChDb ch;
    private final StockMovementRepository movements;
    private final StockBalanceRepository balances;
    private final ProductRepository products;

    private int passed;
    private int failed;

    public boolean run() {
        passed = 0;
        failed = 0;
        log.info("================ ПРОВЕРКИ ================");
        Timestamp wm = ch.query("SELECT watermark_ts FROM ctl.etl_watermark FINAL WHERE entity = 'stock_movement'",
                rs -> rs.getTimestamp(1)).stream().findFirst().orElse(null);
        if (wm == null) {
            log.warn("ETL ещё не запускался (нет водяного знака). Выполните шаг ETL.");
            return false;
        }

        // ---- 1. Отсутствие дублей
        long dupId = ch.queryLong("SELECT count() FROM (SELECT movement_id FROM dwh.fact_stock_movement FINAL "
                + "GROUP BY movement_id HAVING count() > 1)");
        verdict("Нет дублей movement_id в факте (FINAL)", dupId == 0, "дублей: " + dupId);
        long dupKey = ch.queryLong("SELECT count() FROM (SELECT doc_type, doc_id, doc_line_id, movement_type_id "
                + "FROM dwh.fact_stock_movement FINAL GROUP BY doc_type, doc_id, doc_line_id, movement_type_id "
                + "HAVING count() > 1)");
        verdict("Нет дублей по бизнес-ключу (документ, строка, тип движения)", dupKey == 0, "дублей: " + dupKey);
        long physical = ch.queryLong("SELECT count() FROM dwh.fact_stock_movement");
        long logical = ch.queryLong("SELECT count() FROM dwh.fact_stock_movement FINAL");
        log.info("  [инфо] физических строк в факте: {}, логических (FINAL): {} (разница схлопнется при слиянии кусков)",
                physical, logical);

        // ---- 2. Сверка количества строк: источник = DWH + карантин
        Instant wmTs = wm.toInstant();
        long pgRows = movements.countChangedUntil(wmTs);
        List<UUID> rejectedIds = ch.query("SELECT DISTINCT source_id FROM ctl.quarantine FINAL WHERE entity = 'stock_movement' "
                + "AND source_id NOT IN (SELECT movement_id FROM dwh.fact_stock_movement)", rs -> UUID.fromString(rs.getString(1)));
        verdict("Строки движений: PostgreSQL = DWH + карантин", pgRows == logical + rejectedIds.size(),
                "PostgreSQL=" + pgRows + ", DWH=" + logical + ", карантин=" + rejectedIds.size());

        // ---- 3. Сверка суммы количества со знаком по складам
        // пустой список в IN/NOT IN не всегда допустим, поэтому добавляем несуществующий id
        List<UUID> rejectedParam = rejectedIds.isEmpty() ? List.of(new UUID(0L, 0L)) : rejectedIds;
        Map<UUID, BigDecimal> pgSigned = toMap(movements.signedQuantityByWarehouse(wmTs, rejectedParam));
        Map<UUID, BigDecimal> dwhSigned = chSumByWarehouse("SELECT warehouse_id, sum(quantity_signed) "
                + "FROM dwh.fact_stock_movement FINAL GROUP BY warehouse_id");
        compareMaps("Сумма количества со знаком по складам: PostgreSQL = DWH", pgSigned, dwhSigned);

        // ---- 4. Сверка денежного оборота по складам
        Map<UUID, BigDecimal> pgAmount = toMap(movements.amountByWarehouse(wmTs, rejectedParam));
        Map<UUID, BigDecimal> dwhAmount = chSumByWarehouse("SELECT warehouse_id, sum(amount) "
                + "FROM dwh.fact_stock_movement FINAL GROUP BY warehouse_id");
        compareMaps("Сумма (количество x цена) по складам: PostgreSQL = DWH", pgAmount, dwhAmount);

        // ---- 5. Витрина оборота = факт
        BigDecimal factReceived = ch.query("SELECT sumIf(quantity, movement_type = 'RECEIPT') FROM dwh.fact_stock_movement FINAL",
                rs -> rs.getBigDecimal(1)).get(0);
        BigDecimal martReceived = ch.query("SELECT sum(received_qty) FROM mart.turnover_daily FINAL",
                rs -> rs.getBigDecimal(1)).get(0);
        verdict("Витрина оборота: принятое количество = факт", sameNumber(factReceived, martReceived),
                "факт=" + factReceived + ", витрина=" + martReceived);
        BigDecimal factShipped = ch.query("SELECT sumIf(quantity, movement_type = 'SHIPMENT') FROM dwh.fact_stock_movement FINAL",
                rs -> rs.getBigDecimal(1)).get(0);
        BigDecimal martShipped = ch.query("SELECT sum(shipped_qty) FROM mart.turnover_daily FINAL",
                rs -> rs.getBigDecimal(1)).get(0);
        verdict("Витрина оборота: отгруженное количество = факт", sameNumber(factShipped, martShipped),
                "факт=" + factShipped + ", витрина=" + martShipped);
        long factOps = logical;
        long martOps = ch.queryLong("SELECT sum(ops_count) FROM mart.turnover_daily FINAL");
        verdict("Витрина оборота: число операций = число строк факта", factOps == martOps,
                "факт=" + factOps + ", витрина=" + martOps);

        // ---- 6. Витрина остатков = остатки OLTP (stock_balance)
        Map<UUID, BigDecimal> pgBalance = toMap(balances.sumByWarehouse());
        Map<UUID, BigDecimal> martBalance = chSumByWarehouse("SELECT warehouse_id, sum(closing_qty) FROM mart.stock_daily FINAL "
                + "WHERE stock_date = (SELECT max(stock_date) FROM mart.stock_daily) GROUP BY warehouse_id");
        compareMaps("Остатки на последнюю дату: витрина stock_daily = stock_balance в PostgreSQL", pgBalance, martBalance);
        long negative = ch.queryLong("SELECT count() FROM mart.stock_daily FINAL WHERE closing_qty < 0");
        verdict("Нет отрицательных остатков в витрине (логическая согласованность операций)", negative == 0,
                "строк с отрицательным остатком: " + negative);

        // ---- 7. Измерения
        long pgProducts = products.countChangedUntil(wmTs);
        long dimProducts = ch.queryLong("SELECT uniqExact(product_id) FROM dwh.dim_product");
        verdict("Все товары источника есть в dim_product", pgProducts == dimProducts,
                "PostgreSQL=" + pgProducts + ", DWH=" + dimProducts);
        log.info("  [инфо] версий товаров в dim_product (SCD2): {}, товаров с несколькими версиями: {}",
                ch.queryLong("SELECT count() FROM dwh.dim_product FINAL"),
                ch.queryLong("SELECT count() FROM (SELECT product_id FROM dwh.dim_product FINAL GROUP BY product_id HAVING count() > 1)"));

        // ---- Информационные таблицы
        log.info("Карантин по причинам:\n{}", ch.queryTable(
                "SELECT reason_code, count() AS cnt FROM ctl.quarantine FINAL GROUP BY reason_code ORDER BY cnt DESC", 20));
        log.info("Последние запуски ETL:\n{}", ch.queryTable(
                "SELECT batch_id, mode, status, rows_read, rows_loaded, rows_rejected, finished_at, "
                        + "substring(error_message, 1, 60) AS error FROM ctl.etl_log FINAL ORDER BY batch_id DESC LIMIT 8", 8));

        log.info("ИТОГО проверок: успешно={}, провалено={}", passed, failed);
        if (failed == 0) {
            log.info("ВСЕ ПРОВЕРКИ ПРОЙДЕНЫ");
        } else {
            log.error("ЕСТЬ ПРОВАЛЕННЫЕ ПРОВЕРКИ");
        }
        return failed == 0;
    }

    private void verdict(String title, boolean ok, String details) {
        if (ok) {
            passed++;
            log.info("  [OK]   {} ({})", title, details);
        } else {
            failed++;
            log.error("  [FAIL] {} ({})", title, details);
        }
    }

    private void compareMaps(String title, Map<UUID, BigDecimal> expected, Map<UUID, BigDecimal> actual) {
        List<String> diffs = new ArrayList<>();
        Map<UUID, BigDecimal> all = new TreeMap<>(expected);
        for (UUID k : actual.keySet()) {
            all.putIfAbsent(k, BigDecimal.ZERO);
        }
        for (UUID k : all.keySet()) {
            BigDecimal e = expected.getOrDefault(k, BigDecimal.ZERO);
            BigDecimal a = actual.getOrDefault(k, BigDecimal.ZERO);
            if (!sameNumber(e, a)) {
                diffs.add("склад " + k + ": источник=" + e.toPlainString() + ", приёмник=" + a.toPlainString());
            }
        }
        verdict(title, diffs.isEmpty(), diffs.isEmpty() ? "складов: " + all.size() : String.join("; ", diffs));
    }

    private static boolean sameNumber(BigDecimal a, BigDecimal b) {
        BigDecimal x = a == null ? BigDecimal.ZERO : a;
        BigDecimal y = b == null ? BigDecimal.ZERO : b;
        return x.subtract(y).abs().compareTo(TOLERANCE) <= 0;
    }

    private Map<UUID, BigDecimal> chSumByWarehouse(String sql) {
        Map<UUID, BigDecimal> m = new TreeMap<>();
        for (Object[] r : ch.query(sql, rs -> new Object[]{UUID.fromString(rs.getString(1)), rs.getBigDecimal(2)})) {
            m.put((UUID) r[0], (BigDecimal) r[1]);
        }
        return m;
    }

    /** Строки [warehouseId, сумма] из JPQL-запроса -> карта склад -> сумма. */
    private static Map<UUID, BigDecimal> toMap(List<Object[]> rows) {
        Map<UUID, BigDecimal> m = new TreeMap<>();
        for (Object[] r : rows) {
            m.put((UUID) r[0], r[1] == null ? BigDecimal.ZERO : (BigDecimal) r[1]);
        }
        return m;
    }
}
