package ru.itmo.dwh.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.itmo.dwh.jdbc.ChDb;
import ru.itmo.dwh.jdbc.PgDb;
import ru.itmo.dwh.util.Sql;

/** Создание и пересоздание структур: схема wh в PostgreSQL и базы ctl/stg/dwh/mart в ClickHouse. */
@Service
@Slf4j
@RequiredArgsConstructor
public class SchemaService {

    private static final String[] CH_SCRIPTS = {
            "sql/clickhouse/01_databases.sql",
            "sql/clickhouse/02_ctl.sql",
            "sql/clickhouse/03_stg.sql",
            "sql/clickhouse/04_dwh.sql",
            "sql/clickhouse/05_mart.sql"
    };
    private static final String[] CH_DATABASES = {"mart", "dwh", "stg", "ctl"};

    private final PgDb pg;
    private final ChDb ch;

    /** Создаёт всё, чего ещё нет. Существующие данные не трогает. */
    public void createAll() {
        createOltp();
        createDwh();
    }

    /** Удаляет и создаёт заново и OLTP, и DWH. */
    public void resetAll() {
        resetOltp();
        resetDwh();
    }

    public void createOltp() {
        // PostgreSQL умеет выполнять скрипт целиком (включая $$-блоки функций и DO)
        pg.execute(Sql.resource("sql/oltp/01_schema.sql"));
        log.info("PostgreSQL: схема wh создана/проверена");
    }

    public void resetOltp() {
        pg.execute("DROP SCHEMA IF EXISTS wh CASCADE");
        log.info("PostgreSQL: схема wh удалена");
        createOltp();
    }

    public void createDwh() {
        for (String script : CH_SCRIPTS) {
            ch.executeAll(Sql.resource(script));
        }
        if (ch.queryLong("SELECT count() FROM dwh.dim_date") == 0) {
            ch.executeAll(Sql.resource("sql/clickhouse/90_seed.sql"));
            log.info("ClickHouse: календарь dim_date и неизвестные члены измерений загружены");
        }
        log.info("ClickHouse: базы ctl, stg, dwh, mart созданы/проверены");
    }

    public void resetDwh() {
        for (String db : CH_DATABASES) {
            ch.execute("DROP DATABASE IF EXISTS " + db + " SYNC");
        }
        log.info("ClickHouse: базы ctl, stg, dwh, mart удалены");
        createDwh();
    }

    public void createPgIndexes() {
        pg.execute(Sql.resource("sql/oltp/02_analytic_indexes.sql"));
        log.info("PostgreSQL: аналитические индексы созданы");
    }

    public void dropPgIndexes() {
        pg.execute(Sql.resource("sql/oltp/03_drop_analytic_indexes.sql"));
        log.info("PostgreSQL: аналитические индексы удалены");
    }
}
