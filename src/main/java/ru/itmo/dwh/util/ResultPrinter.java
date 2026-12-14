package ru.itmo.dwh.util;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Форматирует ResultSet в текстовую таблицу для лога. */
public final class ResultPrinter {

    private static final int MAX_CELL = 38;

    private ResultPrinter() {
    }

    public static String format(ResultSet rs, int maxRows) throws SQLException {
        ResultSetMetaData md = rs.getMetaData();
        int cols = md.getColumnCount();
        String[] header = new String[cols];
        for (int i = 0; i < cols; i++) {
            header[i] = md.getColumnLabel(i + 1);
        }
        List<String[]> rows = new ArrayList<>();
        long total = 0;
        while (rs.next()) {
            total++;
            if (rows.size() < maxRows) {
                String[] row = new String[cols];
                for (int i = 0; i < cols; i++) {
                    Object o = rs.getObject(i + 1);
                    String s = o == null ? "NULL" : String.valueOf(o);
                    row[i] = s.length() > MAX_CELL ? s.substring(0, MAX_CELL - 1) + "…" : s;
                }
                rows.add(row);
            }
        }
        int[] w = new int[cols];
        for (int i = 0; i < cols; i++) {
            w[i] = header[i].length();
            for (String[] r : rows) {
                w[i] = Math.max(w[i], r[i].length());
            }
        }
        StringBuilder sb = new StringBuilder();
        appendRow(sb, header, w);
        StringBuilder sep = new StringBuilder();
        for (int i = 0; i < cols; i++) {
            sep.append(i == 0 ? "" : "-+-").append("-".repeat(w[i]));
        }
        sb.append(sep).append('\n');
        for (String[] r : rows) {
            appendRow(sb, r, w);
        }
        if (total > rows.size()) {
            sb.append("... ещё ").append(total - rows.size()).append(" строк(и), всего ").append(total).append('\n');
        } else if (total == 0) {
            sb.append("(нет строк)\n");
        }
        return sb.toString();
    }

    private static void appendRow(StringBuilder sb, String[] cells, int[] w) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                sb.append(" | ");
            }
            sb.append(cells[i]).append(" ".repeat(Math.max(0, w[i] - cells[i].length())));
        }
        sb.append('\n');
    }
}
