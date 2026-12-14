package ru.itmo.dwh.service.etl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.itmo.dwh.config.AppProperties;
import ru.itmo.dwh.exception.DbException;
import ru.itmo.dwh.exception.EtlFailure;
import ru.itmo.dwh.jdbc.ChDb;
import ru.itmo.dwh.jdbc.PgDb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * ETL: PostgreSQL (OLTP) -> staging -> контроль качества -> DWH -> витрины.
 * <p>
 * Extract выполняет Java (потоковое чтение курсором + пакетная вставка в staging),
 * Transform / Data Quality / Load выполняет сам ClickHouse SQL-скриптами из resources/etl
 * (набор строк обрабатывается на порядки быстрее, чем построчно в Java).
 * <p>
 * Идемпотентность и устойчивость к сбоям:
 * 1) watermark двигается только после полного успеха запуска;
 * 2) факты вставляются, только если пары (movement_id, версия) ещё нет в DWH;
 * 3) версия товара (SCD2) создаётся, только если изменился хэш атрибутов;
 * 4) витрины пересчитываются по ключам среза целиком, а не прибавлением;
 * 5) карантин дедуплицируется ключом сортировки ReplacingMergeTree.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class EtlService {

    private static final AtomicLong LAST_BATCH = new AtomicLong();
    private static final Timestamp EPOCH = Timestamp.from(Instant.EPOCH);

    private final PgDb pg;
    private final ChDb ch;
    private final EtlLog etlLog;
    private final AppProperties.Etl cfg;

    /**
     * Один запуск ETL. Если failAfter != NONE, после указанной стадии выбрасывается EtlFailure.
     */
    public void run(FailPoint failAfter) {
        long batchId = newBatchId();
        Timestamp startedAt = new Timestamp(System.currentTimeMillis());
        boolean initial = etlLog.watermark(EtlEntity.STOCK_MOVEMENT.name()) == null;
        String mode = initial ? "INITIAL" : "INCREMENTAL";
        etlLog.start(batchId, mode, startedAt);
        log.info("ETL batch_id={} режим={}{}", batchId, mode,
                failAfter == FailPoint.NONE ? "" : " (имитация сбоя после стадии " + failAfter + ")");

        long totalRead = 0;
        long totalLoaded = 0;
        long totalRejected = 0;
        try {
            Timestamp upper = upperBound();
            Timestamp extractedAt = new Timestamp(System.currentTimeMillis());

            // 1. EXTRACT
            List<EtlEntity> entities = List.of(EtlEntity.CATEGORY, EtlEntity.SUPPLIER, EtlEntity.WAREHOUSE,
                    EtlEntity.MOVEMENT_TYPE, EtlEntity.PRODUCT, EtlEntity.STOCK_MOVEMENT);
            Map<String, Long> read = new LinkedHashMap<>();
            Map<String, Timestamp> from = new HashMap<>();
            for (EtlEntity e : entities) {
                Timestamp wm = e.incremental() ? etlLog.watermark(e.name()) : null;
                Timestamp lower = wm == null ? EPOCH : Timestamp.from(wm.toInstant().minusSeconds(cfg.overlapSeconds()));
                
                from.put(e.name(), wm == null ? EPOCH : wm);
                long n = extract(e, lower, upper, batchId, extractedAt);
                read.put(e.name(), n);
                if (e.incremental()) {
                    totalRead += n; // статический справочник типов движений в статистику «прочитано» не входит
                }
                log.info("  extract {}: прочитано {} строк (окно изменения ({}, {}])", e.name(), n,
                        e.incremental() ? lower : "-", e.incremental() ? upper : "-");
            }
            failIf(failAfter, FailPoint.EXTRACT);

            // 2. DIMENSIONS
            Map<String, Object> vars = baseVars(batchId);
            Map<String, Long> loaded = new LinkedHashMap<>();
            loaded.put("category", loadDim(read, "category", "dim_category", "sql/etl/dim_category.sql", vars));
            loaded.put("supplier", loadDim(read, "supplier", "dim_supplier", "sql/etl/dim_supplier.sql", vars));
            loaded.put("warehouse", loadDim(read, "warehouse", "dim_warehouse", "sql/etl/dim_warehouse.sql", vars));
            if (read.get("movement_type") > 0) {
                ch.executeTemplate("sql/etl/dim_movement_type.sql", vars);
            }
            loaded.put("product", loadDim(read, "product", "dim_product", "sql/etl/dim_product.sql", vars));
            log.info("  dims: category={}, supplier={}, warehouse={}, product(новых версий SCD2)={}",
                    loaded.get("category"), loaded.get("supplier"), loaded.get("warehouse"), loaded.get("product"));
            failIf(failAfter, FailPoint.DIMS);

            // 3. DATA QUALITY + FACTS
            long rejected = 0;
            long factsLoaded = 0;
            long clean = 0;
            if (read.get("stock_movement") > 0) {
                ch.executeTemplate("sql/etl/dq_movement.sql", vars);
                long staged = ch.queryLong("SELECT count() FROM stg.stg_movement_dq WHERE batch_id = " + batchId);
                rejected = ch.queryLong("SELECT count() FROM stg.stg_movement_dq WHERE batch_id = " + batchId
                        + " AND reject_code != ''");
                clean = staged - rejected;
                if (rejected > 0) {
                    ch.executeTemplate("sql/etl/quarantine_movement.sql", vars);
                    log.warn("  quality: в карантин отправлено {} из {} строк:\n{}", rejected, staged,
                            ch.queryTable("SELECT reject_code, count() AS cnt FROM stg.stg_movement_dq WHERE batch_id = "
                                    + batchId + " AND reject_code != '' GROUP BY reject_code ORDER BY cnt DESC", 20));
                }
                if (clean > 0) {
                    List<String> range = ch.query("SELECT toString(min(toDate(movement_ts))), toString(max(toDate(movement_ts))) "
                                    + "FROM stg.stg_movement_dq WHERE batch_id = " + batchId + " AND reject_code = ''",
                            rs -> rs.getString(1) + "|" + rs.getString(2));
                    String[] r = range.get(0).split("\\|");
                    Map<String, Object> fv = new HashMap<>(vars);
                    fv.put("batch_min_date", r[0]);
                    fv.put("batch_max_date", r[1]);
                    ch.executeTemplate("sql/etl/fact_movement.sql", fv);
                    factsLoaded = ch.queryLong("SELECT count() FROM dwh.fact_stock_movement WHERE batch_id = " + batchId);
                }
                log.info("  facts: чистых={}, вставлено новых версий={}, отклонено={}", clean, factsLoaded, rejected);
            }
            totalRejected = rejected;
            loaded.put("stock_movement", factsLoaded);
            failIf(failAfter, FailPoint.FACTS);

            // 4. DATA MARTS
            if (clean > 0) {
                refreshMarts(batchId, vars);
            }

            // 5. COMMIT
            for (long v : loaded.values()) {
                totalLoaded += v;
            }
            for (EtlEntity e : entities) {
                long rej = e.name().equals("stock_movement") ? rejected : 0;
                etlLog.entity(batchId, e.name(), read.get(e.name()), loaded.getOrDefault(e.name(), 0L), rej,
                        from.get(e.name()), e.incremental() ? upper : EPOCH);
            }
            for (EtlEntity e : entities) {
                if (e.incremental()) {
                    etlLog.setWatermark(e.name(), upper, batchId);
                }
            }
            etlLog.finish(batchId, mode, startedAt, "SUCCESS", totalRead, totalLoaded, totalRejected, "");
            log.info("ETL batch_id={} SUCCESS: прочитано={}, загружено={}, отклонено={}", batchId, totalRead, totalLoaded, totalRejected);
        } catch (RuntimeException ex) {
            etlLog.finish(batchId, mode, startedAt, "FAILED", totalRead, totalLoaded, totalRejected, String.valueOf(ex.getMessage()));
            log.error("ETL batch_id={} FAILED: {}", batchId, ex.getMessage());
            throw ex;
        }
    }

    // ===================================================================== helpers

    private static long newBatchId() {
        long now = System.currentTimeMillis();
        return LAST_BATCH.updateAndGet(prev -> Math.max(prev + 1, now));
    }

    private void failIf(FailPoint configured, FailPoint stage) {
        if (configured == stage) {
            throw new EtlFailure("Имитация сбоя ETL после стадии " + stage + " (ожидаемая ошибка для сценария «частичный сбой»)");
        }
    }

    /**
     * Верхняя граница выгрузки: now() PostgreSQL минус лаг безопасности. Берём время БД, а не JVM.
     */
    private Timestamp upperBound() {
        return pg.queryTimestamp("SELECT clock_timestamp() - make_interval(secs => ?)",
                (double) cfg.safetyLagSeconds());
    }

    private Map<String, Object> baseVars(long batchId) {
        Map<String, Object> v = new HashMap<>();
        v.put("batch_id", batchId);
        v.put("min_date", cfg.minMovementDate().toString());
        v.put("max_date", cfg.maxMovementDate().toString());
        v.put("max_qty", cfg.maxQuantity());
        v.put("deficit_days", cfg.deficitDays());
        Instant now = Instant.now();
        v.put("version", now.getEpochSecond() * 1_000_000L + now.getNano() / 1000);
        return v;
    }

    private long loadDim(Map<String, Long> read, String entity, String dimTable, String template, Map<String, Object> vars) {
        if (read.get(entity) == 0) {
            return 0;
        }
        ch.executeTemplate(template, vars);
        return ch.queryLong("SELECT count() FROM dwh." + dimTable + " WHERE batch_id = " + vars.get("batch_id"));
    }

    private void refreshMarts(long batchId, Map<String, Object> vars) {
        // Если последняя дата в DWH сдвинулась вперёд (пришли новые дни), у ВСЕХ пар (склад, товар)
        // ряд остатков надо продлить: остаток «переносится» на новые дни. Иначе пересчитываем
        // только пары, затронутые текущим батчем.
        long prevMartMax = ch.queryLong("SELECT toUInt32(max(stock_date)) FROM mart.stock_daily");
        long factMax = ch.queryLong("SELECT toUInt32(max(movement_date)) FROM dwh.fact_stock_movement");
        boolean fullRefresh = factMax > prevMartMax;

        ch.executeTemplate("sql/etl/mart_turnover.sql", vars);

        String whSql = fullRefresh
                ? "SELECT DISTINCT toString(warehouse_id) FROM dwh.fact_stock_movement ORDER BY 1"
                : "SELECT DISTINCT toString(warehouse_id) FROM stg.stg_movement_dq WHERE batch_id = " + batchId
                  + " AND reject_code = '' ORDER BY 1";
        List<String> warehouses = ch.query(whSql, rs -> rs.getString(1));
        for (String wh : warehouses) {
            String whExpr = "toUUID('" + wh + "')";
            Map<String, Object> wv = new HashMap<>(vars);
            wv.put("warehouse_id", whExpr);
            wv.put("product_filter", fullRefresh ? "1"
                    : "product_id IN (SELECT DISTINCT product_id FROM stg.stg_movement_dq WHERE batch_id = "
                      + batchId + " AND reject_code = '' AND warehouse_id = " + whExpr + ")");
            ch.executeTemplate("sql/etl/mart_stock.sql", wv);
        }
        log.info("  marts: turnover_daily пересчитана; stock_daily пересчитана по складам {} ({})", warehouses,
                fullRefresh ? "все товары: календарь DWH продлён" : "только затронутые товары");
    }

    /**
     * Extract: читаем PostgreSQL курсором и пачками пишем в staging ClickHouse. Возвращает число строк.
     */
    private long extract(EtlEntity e, Timestamp lower, Timestamp upper, long batchId, Timestamp extractedAt) {
        try (Connection pc = pg.connection()) {
            pc.setAutoCommit(false); // без этого PostgreSQL отдаёт всю выборку в память драйвера, а не курсором
            try (PreparedStatement ps = pc.prepareStatement(e.pgSql())) {
                ps.setFetchSize(cfg.fetchSize());
                if (e.incremental()) {
                    ps.setTimestamp(1, lower);
                    ps.setTimestamp(2, upper);
                }
                try (ResultSet rs = ps.executeQuery();
                     Connection cc = ch.connection();
                     PreparedStatement ins = cc.prepareStatement(e.chInsert())) {
                    long total = 0;
                    int inBatch = 0;
                    while (rs.next()) {
                        e.binder().bind(rs, ins, batchId, extractedAt);
                        ins.addBatch();
                        total++;
                        if (++inBatch >= cfg.insertBatchSize()) {
                            ins.executeBatch();
                            inBatch = 0;
                        }
                    }
                    if (inBatch > 0) {
                        ins.executeBatch();
                    }
                    return total;
                }
            } finally {
                pc.rollback();
            }
        } catch (SQLException ex) {
            throw new DbException("Extract " + e.name() + ": " + ex.getMessage(), ex);
        }
    }

    /**
     * OPTIMIZE ... FINAL: принудительно сливает куски и схлопывает версии (ReplacingMergeTree).
     */
    public void optimize() {
        for (String t : List.of("dwh.fact_stock_movement", "dwh.dim_product", "dwh.dim_supplier", "dwh.dim_warehouse",
                "dwh.dim_category", "mart.turnover_daily", "mart.stock_daily", "ctl.quarantine")) {
            ch.execute("OPTIMIZE TABLE " + t + " FINAL");
        }
        log.info("OPTIMIZE FINAL выполнен для таблиц DWH, витрин и карантина");
    }
}
