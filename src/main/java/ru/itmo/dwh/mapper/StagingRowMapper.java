package ru.itmo.dwh.mapper;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.UUID;

/**
 * Маппинг строки источника (PostgreSQL, ResultSet) в строку staging-таблицы ClickHouse (PreparedStatement).
 * Порядок столбцов в запросах чтения (EtlEntity.pgSql) и в INSERT (EtlEntity.chInsert) должен совпадать с
 * нумерацией параметров здесь. Первые два параметра любой staging-таблицы: batch_id и extracted_at.
 */
public final class StagingRowMapper {

    private StagingRowMapper() {
    }

    public static void category(ResultSet rs, PreparedStatement ps, long batchId, Timestamp extractedAt) throws SQLException {
        head(ps, batchId, extractedAt);
        ps.setObject(3, rs.getObject(1, UUID.class));
        ps.setString(4, rs.getString(2));
        ps.setInt(5, flag(rs, 3));
        ps.setTimestamp(6, rs.getTimestamp(4));
        ps.setTimestamp(7, rs.getTimestamp(5));
    }

    public static void supplier(ResultSet rs, PreparedStatement ps, long batchId, Timestamp extractedAt) throws SQLException {
        head(ps, batchId, extractedAt);
        ps.setObject(3, rs.getObject(1, UUID.class));
        ps.setString(4, rs.getString(2));
        ps.setString(5, rs.getString(3));
        ps.setString(6, rs.getString(4));
        ps.setInt(7, flag(rs, 5));
        ps.setInt(8, flag(rs, 6));
        ps.setTimestamp(9, rs.getTimestamp(7));
        ps.setTimestamp(10, rs.getTimestamp(8));
    }

    public static void warehouse(ResultSet rs, PreparedStatement ps, long batchId, Timestamp extractedAt) throws SQLException {
        head(ps, batchId, extractedAt);
        ps.setObject(3, rs.getObject(1, UUID.class));
        ps.setString(4, rs.getString(2));
        ps.setString(5, rs.getString(3));
        ps.setString(6, rs.getString(4));
        ps.setInt(7, flag(rs, 5));
        ps.setInt(8, flag(rs, 6));
        ps.setTimestamp(9, rs.getTimestamp(7));
        ps.setTimestamp(10, rs.getTimestamp(8));
    }

    public static void product(ResultSet rs, PreparedStatement ps, long batchId, Timestamp extractedAt) throws SQLException {
        head(ps, batchId, extractedAt);
        ps.setObject(3, rs.getObject(1, UUID.class));
        ps.setString(4, rs.getString(2));
        ps.setString(5, rs.getString(3));
        ps.setObject(6, rs.getObject(4, UUID.class));
        ps.setObject(7, rs.getObject(5, UUID.class));
        ps.setString(8, rs.getString(6));
        ps.setBigDecimal(9, rs.getBigDecimal(7));
        ps.setBigDecimal(10, rs.getBigDecimal(8));
        ps.setInt(11, flag(rs, 9));
        ps.setInt(12, flag(rs, 10));
        ps.setTimestamp(13, rs.getTimestamp(11));
        ps.setTimestamp(14, rs.getTimestamp(12));
    }

    public static void movementType(ResultSet rs, PreparedStatement ps, long batchId, Timestamp extractedAt) throws SQLException {
        head(ps, batchId, extractedAt);
        ps.setObject(3, rs.getObject(1, UUID.class));
        ps.setString(4, rs.getString(2));
        ps.setString(5, rs.getString(3));
        ps.setInt(6, rs.getInt(4));
    }

    /** Движение: quantity, unit_price и doc_* могут быть NULL («грязные» данные принимаются как есть). */
    public static void stockMovement(ResultSet rs, PreparedStatement ps, long batchId, Timestamp extractedAt) throws SQLException {
        head(ps, batchId, extractedAt);
        ps.setObject(3, rs.getObject(1, UUID.class));
        ps.setObject(4, rs.getObject(2, UUID.class));
        ps.setObject(5, rs.getObject(3, UUID.class));
        nullableUuid(rs, 4, ps, 6);
        nullableUuid(rs, 5, ps, 7);
        ps.setObject(8, rs.getObject(6, UUID.class));
        nullableDecimal(rs, 7, ps, 9);
        nullableDecimal(rs, 8, ps, 10);
        ps.setTimestamp(11, rs.getTimestamp(9));
        nullableString(rs, 10, ps, 12);
        nullableUuid(rs, 11, ps, 13);
        nullableUuid(rs, 12, ps, 14);
        ps.setTimestamp(15, rs.getTimestamp(13));
        ps.setTimestamp(16, rs.getTimestamp(14));
    }

    // вспомогательные

    private static void head(PreparedStatement ps, long batchId, Timestamp extractedAt) throws SQLException {
        ps.setLong(1, batchId);
        ps.setTimestamp(2, extractedAt);
    }

    private static int flag(ResultSet rs, int col) throws SQLException {
        return rs.getBoolean(col) ? 1 : 0;
    }

    private static void nullableUuid(ResultSet rs, int rsCol, PreparedStatement ps, int psIdx) throws SQLException {
        UUID v = rs.getObject(rsCol, UUID.class);
        if (v == null) {
            ps.setNull(psIdx, Types.OTHER);
        } else {
            ps.setObject(psIdx, v);
        }
    }

    private static void nullableDecimal(ResultSet rs, int rsCol, PreparedStatement ps, int psIdx) throws SQLException {
        var v = rs.getBigDecimal(rsCol);
        if (v == null) {
            ps.setNull(psIdx, Types.DECIMAL);
        } else {
            ps.setBigDecimal(psIdx, v);
        }
    }

    private static void nullableString(ResultSet rs, int rsCol, PreparedStatement ps, int psIdx) throws SQLException {
        String v = rs.getString(rsCol);
        if (v == null) {
            ps.setNull(psIdx, Types.VARCHAR);
        } else {
            ps.setString(psIdx, v);
        }
    }
}
