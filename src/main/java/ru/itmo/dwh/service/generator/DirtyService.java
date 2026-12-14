package ru.itmo.dwh.service.generator;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import ru.itmo.dwh.config.AppProperties;
import ru.itmo.dwh.entity.GeneratorDirty;
import ru.itmo.dwh.entity.MovementTypes;
import ru.itmo.dwh.entity.Product;
import ru.itmo.dwh.entity.StockMovement;
import ru.itmo.dwh.entity.Warehouse;
import ru.itmo.dwh.repository.GeneratorDirtyRepository;
import ru.itmo.dwh.repository.ProductRepository;
import ru.itmo.dwh.repository.StockMovementRepository;
import ru.itmo.dwh.repository.WarehouseRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Внедрение заведомо некорректных движений (шаг DIRTY) для проверки контроля качества и quarantine.
 * Таблица stock_movement намеренно не имеет CHECK/NOT NULL на эти поля (см. комментарий в схеме).
 * Внедрённые строки фиксируются в wh.generator_dirty. Каждая запись идёт в своей транзакции:
 * сбой одной (например, нехватка прав на отключение внешних ключей) не отменяет остальные.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class DirtyService {

    private static final List<String> KINDS = List.of(
            "NULL_QUANTITY", "NEGATIVE_QUANTITY", "NEGATIVE_PRICE", "FUTURE_DATE", "ANCIENT_DATE", "DUPLICATE",
            "UNKNOWN_PRODUCT", "TRANSFER_SAME_WAREHOUSE", "RECEIPT_WITHOUT_SUPPLIER", "ABSURD_QUANTITY", "MISSING_DOC");

    private final AppProperties.Generator cfg;
    private final GeneratorState state;
    private final ProductRepository products;
    private final WarehouseRepository warehouses;
    private final StockMovementRepository movements;
    private final GeneratorDirtyRepository dirtyLog;
    private final EntityManager em;
    private final TransactionTemplate tx;

    public void dirty() {
        String last = state.get("last_date");
        if (last == null) {
            throw new IllegalStateException("Нет данных. Сначала выполните GENERATE_INIT.");
        }
        int run = state.nextRun("dirty_runs");
        Random rnd = new Random(cfg.seed() * 7L + run * 15_485_863L + 3);
        LocalDate day = LocalDate.parse(last);

        List<UUID> productIds = products.findByDeletedFalseOrderByIdAsc().stream().map(Product::getId).toList();
        List<UUID> warehouseIds = warehouses.findAllByOrderByIdAsc().stream().map(Warehouse::getId).toList();
        Map<String, Integer> counts = new LinkedHashMap<>();

        for (int i = 0; i < cfg.dirtyCount(); i++) {
            String kind = KINDS.get(i % KINDS.size());
            try {
                tx.executeWithoutResult(status -> insertOne(kind, rnd, day, productIds, warehouseIds));
                counts.merge(kind, 1, Integer::sum);
            } catch (RuntimeException e) {
                log.warn("Пропущена запись вида {}: {}", kind, e.getMessage());
            }
        }
        log.info("DIRTY №{}: внедрено некорректных движений: {}", run, counts);
    }

    private void insertOne(String kind, Random rnd, LocalDate day, List<UUID> productIds, List<UUID> warehouseIds) {
        if (kind.equals("DUPLICATE")) {
            insertDuplicate(day, rnd);
            return;
        }
        UUID product = productIds.get(rnd.nextInt(productIds.size()));
        UUID warehouse = warehouseIds.get(rnd.nextInt(warehouseIds.size()));
        UUID counterparty = null;
        UUID type = MovementTypes.SHIPMENT;
        BigDecimal qty = PgWriter.qty(1 + rnd.nextInt(20));
        BigDecimal price = PgWriter.money(10 + rnd.nextInt(490));
        Instant ts = utc(day.atTime(10 + rnd.nextInt(8), rnd.nextInt(60), rnd.nextInt(60)));
        String docType = "SHIPMENT";
        // документ-основание несуществующий: id документа и его строки просто случайные UUID
        UUID docId = Ids.next(rnd);
        UUID docLine = Ids.next(rnd);
        boolean bypassFk = false;

        switch (kind) {
            case "NULL_QUANTITY" -> qty = null;
            case "NEGATIVE_QUANTITY" -> qty = rnd.nextBoolean() ? PgWriter.qty(-(1 + rnd.nextInt(20))) : PgWriter.qty(0);
            case "NEGATIVE_PRICE" -> price = price.negate();
            case "FUTURE_DATE" -> ts = utc(LocalDateTime.of(2099, 1, 1, 12, 0).plusMinutes(rnd.nextInt(10_000)));
            case "ANCIENT_DATE" -> ts = utc(LocalDateTime.of(1999, 5, 5, 12, 0).plusMinutes(rnd.nextInt(10_000)));
            case "UNKNOWN_PRODUCT" -> {
                product = Ids.next(rnd);
                bypassFk = true;
            }
            case "TRANSFER_SAME_WAREHOUSE" -> {
                type = MovementTypes.TRANSFER_OUT;
                counterparty = warehouse;
                docType = "TRANSFER";
            }
            case "RECEIPT_WITHOUT_SUPPLIER" -> {
                type = MovementTypes.RECEIPT;
                docType = "RECEIPT";
            }
            case "ABSURD_QUANTITY" -> qty = PgWriter.qty(5_000_000);
            case "MISSING_DOC" -> {
                docType = null;
                docId = null;
                docLine = null;
            }
            default -> throw new IllegalStateException("Неизвестный вид: " + kind);
        }

        if (bypassFk) {
            // Отключает проверку внешних ключей только на время текущей транзакции (нужны права суперпользователя)
            em.createNativeQuery("SET LOCAL session_replication_role = replica").executeUpdate();
        }
        save(new StockMovement(Ids.next(rnd), product, warehouse, counterparty, null, type, qty, price, ts,
                docType, docId, docLine), kind);
    }

    /** Дубль: полная копия существующего свежего движения под новым id. */
    private void insertDuplicate(LocalDate day, Random rnd) {
        List<StockMovement> template = movements.findDuplicateTemplate(
                utc(day.minusDays(2).atStartOfDay()), rnd.nextInt(500));
        if (!template.isEmpty()) {
            save(template.get(0).copyWithId(Ids.next(rnd)), "DUPLICATE");
        }
    }

    private void save(StockMovement m, String kind) {
        StockMovement saved = movements.saveAndFlush(m);
        dirtyLog.save(new GeneratorDirty(saved.getId(), kind));
    }

    private static Instant utc(LocalDateTime ts) {
        return ts.toInstant(ZoneOffset.UTC);
    }
}
