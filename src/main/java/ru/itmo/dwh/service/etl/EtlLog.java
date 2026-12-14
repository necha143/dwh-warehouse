package ru.itmo.dwh.service.etl;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.itmo.dwh.exception.DbException;
import ru.itmo.dwh.jdbc.ChDb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;

/** Журнал запусков, водяные знаки по сущностям (таблицы ClickHouse в базе ctl). */
@Component
@RequiredArgsConstructor
class EtlLog {

    private final ChDb ch;

    void start(long batchId, String mode, Timestamp startedAt) {
        write(batchId, mode, startedAt, startedAt, "RUNNING", 0, 0, 0, "", 1);
    }

    void finish(long batchId, String mode, Timestamp startedAt, String status,
                long read, long loaded, long rejected, String error) {
        String msg = error == null ? "" : (error.length() > 2000 ? error.substring(0, 2000) : error);
        write(batchId, mode, startedAt, new Timestamp(System.currentTimeMillis()), status, read, loaded, rejected, msg, 2);
    }

    private void write(long batchId, String mode, Timestamp started, Timestamp finished, String status,
                       long read, long loaded, long rejected, String error, int version) {
        try (Connection c = ch.connection(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO ctl.etl_log (batch_id, mode, started_at, finished_at, status, rows_read, rows_loaded, "
                        + "rows_rejected, error_message, _version) VALUES (?,?,?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, batchId);
            ps.setString(2, mode);
            ps.setTimestamp(3, started);
            ps.setTimestamp(4, finished);
            ps.setString(5, status);
            ps.setLong(6, read);
            ps.setLong(7, loaded);
            ps.setLong(8, rejected);
            ps.setString(9, error);
            ps.setInt(10, version);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("etl_log: " + e.getMessage(), e);
        }
    }

    void entity(long batchId, String entity, long read, long loaded, long rejected, Timestamp from, Timestamp to) {
        try (Connection c = ch.connection(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO ctl.etl_log_entity (batch_id, entity, rows_read, rows_loaded, rows_rejected, "
                        + "watermark_from, watermark_to, finished_at) VALUES (?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, batchId);
            ps.setString(2, entity);
            ps.setLong(3, read);
            ps.setLong(4, loaded);
            ps.setLong(5, rejected);
            ps.setTimestamp(6, from);
            ps.setTimestamp(7, to);
            ps.setTimestamp(8, new Timestamp(System.currentTimeMillis()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("etl_log_entity: " + e.getMessage(), e);
        }
    }

    /** Текущий водяной знак сущности или null, если загрузки ещё не было. */
    Timestamp watermark(String entity) {
        List<Timestamp> r = ch.query("SELECT watermark_ts FROM ctl.etl_watermark FINAL WHERE entity = ?",
                rs -> rs.getTimestamp(1), entity);
        return r.isEmpty() ? null : r.get(0);
    }

    void setWatermark(String entity, Timestamp ts, long batchId) {
        try (Connection c = ch.connection(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO ctl.etl_watermark (entity, watermark_ts, batch_id) VALUES (?,?,?)")) {
            ps.setString(1, entity);
            ps.setTimestamp(2, ts);
            ps.setLong(3, batchId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DbException("etl_watermark: " + e.getMessage(), e);
        }
    }
}
