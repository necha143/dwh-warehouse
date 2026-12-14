package ru.itmo.dwh.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.itmo.dwh.config.AppProperties;
import ru.itmo.dwh.jdbc.ChDb;
import ru.itmo.dwh.util.Sql;

import java.util.ArrayList;
import java.util.List;

/** Выполняет аналитические запросы из resources/analytics/queries.sql и печатает результаты. */
@Service
@Slf4j
@RequiredArgsConstructor
public class AnalyticsService {

    private final ChDb ch;
    private final AppProperties.Analytics cfg;

    public void run() {
        List<String[]> queries = parse(Sql.resource("sql/analytics/queries.sql"));
        List<String> failed = new ArrayList<>();
        for (String[] q : queries) {
            long t0 = System.nanoTime();
            try {
                String table = ch.queryTable(q[1], cfg.maxRows());
                log.info("\n=== {} ({} мс) ===\n{}", q[0], (System.nanoTime() - t0) / 1_000_000, table);
            } catch (RuntimeException e) {
                failed.add(q[0]);
                log.error("Запрос не выполнен: {}\n{}", q[0], e.getMessage());
            }
        }
        log.info("Аналитических запросов выполнено: {} из {}", queries.size() - failed.size(), queries.size());
        if (!failed.isEmpty()) {
            throw new IllegalStateException("Не выполнены запросы: " + failed);
        }
    }

    /** Разбор файла: блок начинается строкой "-- @name: ...", далее текст запроса до следующего блока. */
    static List<String[]> parse(String script) {
        List<String[]> result = new ArrayList<>();
        String name = null;
        StringBuilder sb = new StringBuilder();
        for (String line : script.split("\\R")) {
            if (line.startsWith("-- @name:")) {
                add(result, name, sb);
                name = line.substring("-- @name:".length()).trim();
                sb = new StringBuilder();
            } else if (name != null) {
                sb.append(line).append('\n');
            }
        }
        add(result, name, sb);
        return result;
    }

    private static void add(List<String[]> result, String name, StringBuilder sb) {
        if (name == null) {
            return;
        }
        String sql = Sql.stripComments(sb.toString()).trim();
        while (sql.endsWith(";")) {
            sql = sql.substring(0, sql.length() - 1).trim();
        }
        if (!sql.isEmpty()) {
            result.add(new String[]{name, sql});
        }
    }
}
