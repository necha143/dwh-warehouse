package ru.itmo.dwh.jdbc;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.stereotype.Component;
import ru.itmo.dwh.config.AppProperties;

/**
 * Пул соединений с ClickHouse (DWH). Это не JPA-источник: ClickHouse работает только через SQL.
 */
@Component
public class ChDb extends Db implements AutoCloseable {

    private final HikariDataSource pool;

    public ChDb(AppProperties props, HikariDataSource pool) {
        super("ClickHouse", createPool(props.ch()));
        this.pool = pool;
    }

    private static HikariDataSource createPool(AppProperties.Ch ch) {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(ch.url());
        cfg.setUsername(ch.username());
        cfg.setPassword(ch.password());
        cfg.setMaximumPoolSize(ch.poolSize());
        cfg.setPoolName("ClickHouse");
        cfg.setConnectionTestQuery("SELECT 1");
        try {
            return new HikariDataSource(cfg);
        } catch (RuntimeException e) {
            Throwable root = e;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            throw new IllegalStateException("Не удалось подключиться к ClickHouse (" + ch.url() + "). "
                    + "Запущена ли база и верны ли app.ch.url / username / password? Причина: " + root.getMessage(), e);
        }
    }

    @Override
    public void close() {
        pool.close();
    }
}
