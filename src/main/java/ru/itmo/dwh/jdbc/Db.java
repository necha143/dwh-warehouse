package ru.itmo.dwh.jdbc;

import ru.itmo.dwh.exception.DbException;
import ru.itmo.dwh.util.ResultPrinter;
import ru.itmo.dwh.util.Sql;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;

/** Тонкая обёртка над пулом соединений: execute / query без шаблонного кода. */
public abstract class Db {

    private final String title;
    protected final DataSource ds;

    protected Db(String title, DataSource ds) {
        this.title = title;
        this.ds = ds;
    }

    public String title() {
        return title;
    }

    public Connection connection() {
        try {
            return ds.getConnection();
        } catch (SQLException e) {
            throw new DbException(title + ": не удалось получить соединение", e);
        }
    }

    /** Выполняет одну команду (DDL / INSERT ... SELECT). */
    public void execute(String sql) {
        try (Connection c = connection(); Statement st = c.createStatement()) {
            st.execute(sql);
        } catch (SQLException e) {
            throw new DbException(title + ": ошибка выполнения SQL: " + shorten(sql) + "\n" + e.getMessage(), e);
        }
    }

    /** Выполняет несколько команд, разделённых ';' (для ClickHouse). */
    public void executeAll(String script) {
        for (String sql : Sql.split(script)) {
            execute(sql);
        }
    }

    /** Загружает SQL-шаблон из classpath, подставляет переменные и выполняет. */
    public void executeTemplate(String resource, Map<String, ?> vars) {
        String sql = Sql.stripComments(Sql.render(Sql.resource(resource), vars));
        execute(sql);
    }

    public <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) {
        try (Connection c = connection(); PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                List<T> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(mapper.map(rs));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new DbException(title + ": ошибка запроса: " + shorten(sql) + "\n" + e.getMessage(), e);
        }
    }

    /** Первое значение первой строки как long (0, если строк нет или NULL). */
    public long queryLong(String sql, Object... params) {
        List<Long> r = query(sql, rs -> rs.getLong(1), params);
        return r.isEmpty() ? 0L : r.get(0);
    }

    public String queryString(String sql, Object... params) {
        List<String> r = query(sql, rs -> rs.getString(1), params);
        return r.isEmpty() ? null : r.get(0);
    }

    public Timestamp queryTimestamp(String sql, Object... params) {
        List<Timestamp> r = query(sql, rs -> rs.getTimestamp(1), params);
        return r.isEmpty() ? null : r.get(0);
    }

    /** Выполняет запрос и возвращает отформатированную таблицу (для лога). */
    public String queryTable(String sql, int maxRows) {
        try (Connection c = connection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return ResultPrinter.format(rs, maxRows);
        } catch (SQLException e) {
            throw new DbException(title + ": ошибка запроса: " + shorten(sql) + "\n" + e.getMessage(), e);
        }
    }

    protected static void bind(PreparedStatement ps, Object[] params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            Object p = params[i];
            int idx = i + 1;
            if (p instanceof String s) {
                ps.setString(idx, s);
            } else if (p instanceof Long l) {
                ps.setLong(idx, l);
            } else if (p instanceof Integer n) {
                ps.setInt(idx, n);
            } else if (p instanceof Timestamp t) {
                ps.setTimestamp(idx, t);
            } else if (p instanceof BigDecimal b) {
                ps.setBigDecimal(idx, b);
            } else {
                ps.setObject(idx, p);
            }
        }
    }

    public static String shorten(String sql) {
        String s = sql.replaceAll("\\s+", " ").trim();
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }
}
