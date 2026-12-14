package ru.itmo.dwh.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.itmo.dwh.jdbc.ChDb;
import ru.itmo.dwh.jdbc.PgDb;

import java.util.List;

/** Количество строк во всех таблицах обеих БД (шаг STATS). */
@Service
@Slf4j
@RequiredArgsConstructor
public class StatsService {

    private final PgDb pg;
    private final ChDb ch;

    public void print() {
        StringBuilder sb = new StringBuilder("\nPostgreSQL (OLTP, схема wh):\n");
        for (String t : List.of("category", "supplier", "warehouse", "product", "receipt", "receipt_item", "shipment",
                "shipment_item", "transfer", "transfer_item", "stock_movement", "stock_balance")) {
            sb.append(String.format("  %-22s %,12d%n", t, pg.queryLong("SELECT count(*) FROM wh." + t)));
        }
        sb.append("ClickHouse:\n");
        for (String t : List.of("stg.stg_stock_movement", "stg.stg_movement_dq", "dwh.dim_date", "dwh.dim_product",
                "dwh.dim_supplier", "dwh.dim_warehouse", "dwh.dim_category", "dwh.fact_stock_movement",
                "mart.turnover_daily", "mart.stock_daily", "ctl.quarantine", "ctl.etl_log", "ctl.etl_watermark")) {
            sb.append(String.format("  %-26s %,12d%n", t, ch.queryLong("SELECT count() FROM " + t)));
        }
        log.info(sb.toString());
    }
}
