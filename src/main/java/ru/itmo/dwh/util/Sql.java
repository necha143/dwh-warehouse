package ru.itmo.dwh.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Работа с SQL-файлами из classpath: загрузка, подстановка переменных, разбиение на команды. */
public final class Sql {

    private Sql() {
    }

    /** Загружает ресурс classpath (например "etl/dim_product.sql") как строку UTF-8. */
    public static String resource(String path) {
        try (InputStream in = Sql.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Не найден ресурс " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось прочитать ресурс " + path, e);
        }
    }

    /** Подставляет ${имя} из словаря. Если остались неподставленные переменные, это ошибка. */
    public static String render(String template, Map<String, ?> vars) {
        String result = template;
        for (Map.Entry<String, ?> e : vars.entrySet()) {
            result = result.replace("${" + e.getKey() + "}", String.valueOf(e.getValue()));
        }
        int idx = result.indexOf("${");
        if (idx >= 0) {
            throw new IllegalStateException("Не подставлена переменная в SQL: "
                    + result.substring(idx, Math.min(result.length(), idx + 30)));
        }
        return result;
    }

    /** Удаляет комментарии "-- ..." до конца строки. */
    public static String stripComments(String sql) {
        StringBuilder sb = new StringBuilder();
        for (String line : sql.split("\\R", -1)) {
            int pos = line.indexOf("--");
            sb.append(pos >= 0 ? line.substring(0, pos) : line).append('\n');
        }
        return sb.toString().trim();
    }

    /** Делит скрипт на отдельные команды по ';' (для ClickHouse: процедурных блоков в DDL нет). */
    public static List<String> split(String script) {
        List<String> result = new ArrayList<>();
        for (String part : stripComments(script).split(";")) {
            String s = part.trim();
            if (!s.isEmpty()) {
                result.add(s);
            }
        }
        return result;
    }
}
