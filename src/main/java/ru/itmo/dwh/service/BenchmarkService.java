package ru.itmo.dwh.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.itmo.dwh.config.AppProperties;
import ru.itmo.dwh.exception.DbException;
import ru.itmo.dwh.jdbc.ChDb;
import ru.itmo.dwh.jdbc.Db;
import ru.itmo.dwh.jdbc.PgDb;
import ru.itmo.dwh.util.Sql;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Сравнение PostgreSQL и ClickHouse на функционально сопоставимых запросах (resources/benchmark/tasks.sql).
 * Для каждой задачи: прогрев, затем N замеров. Время включает получение всех строк результата.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class BenchmarkService {

    private record Task(String name, String pg, String ch) {
    }

    private final PgDb pg;
    private final ChDb ch;
    private final AppProperties.Benchmark cfg;

    public void run() {
        List<Task> tasks = parse(Sql.resource("sql/benchmark/tasks.sql"));
        long pgRows = pg.queryLong("SELECT count(*) FROM wh.stock_movement");
        long chRows = ch.queryLong("SELECT count() FROM dwh.fact_stock_movement");
        long indexes = pg.queryLong("SELECT count(*) FROM pg_indexes WHERE schemaname = 'wh' AND indexname LIKE 'ix_sm_%'");
        log.info("Бенчмарк: PostgreSQL stock_movement={} строк (аналитических индексов: {}), ClickHouse факт={} строк; "
                + "прогрев={}, замеров={}", pgRows, indexes, chRows, cfg.warmupRuns(), cfg.runs());

        StringBuilder sb = new StringBuilder("\n");
        sb.append(String.format("%-4s %-16s %-16s %-10s %s%n", "", "PostgreSQL, мс", "ClickHouse, мс", "PG / CH", "задача (медиана; мин-макс)"));
        for (Task t : tasks) {
            long[] p = measure(pg, t.pg());
            long[] c = measure(ch, t.ch());
            double ratio = c[0] == 0 ? 0 : (double) p[0] / c[0];
            sb.append(String.format("%-4s %-16s %-16s %-10s %s (строк результата: PG=%d, CH=%d)%n", "",
                    p[0] + " (" + p[1] + "-" + p[2] + ")", c[0] + " (" + c[1] + "-" + c[2] + ")",
                    String.format("%.1fx", ratio), t.name(), p[3], c[3]));
        }
        log.info(sb.toString());
    }

    /** Возвращает {медиана_мс, мин_мс, макс_мс, строк_в_результате}. */
    private long[] measure(Db db, String sql) {
        String q = Sql.stripComments(sql).trim();
        long rows = 0;
        for (int i = 0; i < cfg.warmupRuns(); i++) {
            rows = drain(db, q);
        }
        List<Long> times = new ArrayList<>();
        for (int i = 0; i < cfg.runs(); i++) {
            long t0 = System.nanoTime();
            rows = drain(db, q);
            times.add((System.nanoTime() - t0) / 1_000_000);
        }
        Collections.sort(times);
        return new long[]{times.get(times.size() / 2), times.get(0), times.get(times.size() - 1), rows};
    }

    private long drain(Db db, String sql) {
        try (Connection c = db.connection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            long n = 0;
            while (rs.next()) {
                n++;
            }
            return n;
        } catch (SQLException e) {
            throw new DbException(db.title() + ": ошибка в запросе бенчмарка: " + Db.shorten(sql) + "\n" + e.getMessage(), e);
        }
    }

    /** Разбор: "-- @task: имя", затем "-- @pg" (SQL для PostgreSQL) и "-- @ch" (SQL для ClickHouse). */
    static List<Task> parse(String script) {
        List<Task> tasks = new ArrayList<>();
        String name = null;
        StringBuilder pgSql = new StringBuilder();
        StringBuilder chSql = new StringBuilder();
        StringBuilder current = null;
        for (String line : script.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("-- @task:")) {
                addTask(tasks, name, pgSql, chSql);
                name = trimmed.substring("-- @task:".length()).trim();
                pgSql = new StringBuilder();
                chSql = new StringBuilder();
                current = null;
            } else if (trimmed.equals("-- @pg")) {
                current = pgSql;
            } else if (trimmed.equals("-- @ch")) {
                current = chSql;
            } else if (name != null && current != null) {
                current.append(line).append('\n');
            }
        }
        addTask(tasks, name, pgSql, chSql);
        return tasks;
    }

    private static void addTask(List<Task> tasks, String name, StringBuilder pg, StringBuilder ch) {
        if (name != null && pg.length() > 0 && ch.length() > 0) {
            tasks.add(new Task(name, pg.toString().trim(), ch.toString().trim()));
        }
    }
}
