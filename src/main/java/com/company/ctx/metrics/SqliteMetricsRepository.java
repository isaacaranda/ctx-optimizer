package com.company.ctx.metrics;

import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * SQLite-backed implementation of {@link MetricsRepository}.
 *
 * <p>Design choices:
 * <ul>
 *   <li>WAL journal mode for concurrent read access without blocking writes.</li>
 *   <li>busy_timeout of 5 000 ms so parallel hook invocations back-off gracefully.</li>
 *   <li>{@code MAX(original_bytes - optimized_bytes, 0)} prevents negative savings
 *       when an optimizer increases payload size.</li>
 *   <li>All public methods swallow {@link SQLException} so callers are never
 *       interrupted by a storage failure.</li>
 *   <li>No command text, file paths, prompts, code, output, secrets, usernames,
 *       or hostnames are stored — only numeric measurements and the optimizer name.</li>
 * </ul>
 * </p>
 */
public class SqliteMetricsRepository implements MetricsRepository, AutoCloseable {

    private static final String CREATE_TABLE = """
            CREATE TABLE IF NOT EXISTS optimization_metrics (
                id             INTEGER PRIMARY KEY AUTOINCREMENT,
                occurred_at    INTEGER NOT NULL,
                session_id     TEXT    NOT NULL,
                optimizer      TEXT    NOT NULL,
                original_bytes INTEGER NOT NULL,
                optimized_bytes INTEGER NOT NULL,
                original_lines INTEGER NOT NULL,
                optimized_lines INTEGER NOT NULL
            )
            """;

    private static final String CREATE_IDX_OCCURRED_AT =
            "CREATE INDEX IF NOT EXISTS idx_occurred_at ON optimization_metrics(occurred_at)";

    private static final String CREATE_IDX_SESSION_ID =
            "CREATE INDEX IF NOT EXISTS idx_session_id ON optimization_metrics(session_id)";

    private static final String INSERT = """
            INSERT INTO optimization_metrics
                (occurred_at, session_id, optimizer,
                 original_bytes, optimized_bytes, original_lines, optimized_lines)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SUMMARY_ALL = """
            SELECT COUNT(*),
                   COALESCE(SUM(MAX(original_bytes - optimized_bytes, 0)), 0),
                   COALESCE(SUM(original_bytes), 0),
                   COALESCE(SUM(optimized_bytes), 0)
            FROM optimization_metrics
            WHERE occurred_at >= ?
            """;

    private static final String SUMMARY_SESSION = """
            SELECT COUNT(*),
                   COALESCE(SUM(MAX(original_bytes - optimized_bytes, 0)), 0),
                   COALESCE(SUM(original_bytes), 0),
                   COALESCE(SUM(optimized_bytes), 0)
            FROM optimization_metrics
            WHERE occurred_at >= ? AND session_id = ?
            """;

    private static final String DAILY = """
            SELECT DATE(occurred_at / 1000, 'unixepoch', 'localtime'),
                   COUNT(*),
                   COALESCE(SUM(MAX(original_bytes - optimized_bytes, 0)), 0)
            FROM optimization_metrics
            WHERE occurred_at >= ?
            GROUP BY DATE(occurred_at / 1000, 'unixepoch', 'localtime')
            ORDER BY 1 DESC
            """;

    private static final String RECENT = """
            SELECT occurred_at, session_id, optimizer,
                   original_bytes, optimized_bytes, original_lines, optimized_lines
            FROM optimization_metrics
            WHERE occurred_at >= ?
            ORDER BY occurred_at DESC
            LIMIT ?
            """;

    private static final String PURGE = "DELETE FROM optimization_metrics WHERE occurred_at < ?";

    private final Connection connection;

    /**
     * Opens (or creates) a SQLite database at {@code dbPath} and initialises
     * the schema.
     *
     * @throws SQLException if the database cannot be opened or the schema
     *                      cannot be created
     */
    public SqliteMetricsRepository(Path dbPath) throws SQLException {
        String url = "jdbc:sqlite:" + dbPath.toAbsolutePath();
        connection = DriverManager.getConnection(url);
        initSchema();
    }

    private void initSchema() throws SQLException {
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("PRAGMA journal_mode=WAL");
            stmt.execute("PRAGMA busy_timeout=5000");
            stmt.execute("PRAGMA foreign_keys=ON");
            stmt.execute(CREATE_TABLE);
            stmt.execute(CREATE_IDX_OCCURRED_AT);
            stmt.execute(CREATE_IDX_SESSION_ID);
        }
    }

    @Override
    public void record(OptimizationMetric metric) {
        try (PreparedStatement ps = connection.prepareStatement(INSERT)) {
            ps.setLong(1, metric.occurredAt().toEpochMilli());
            ps.setString(2, metric.sessionId());
            ps.setString(3, metric.optimizer());
            ps.setLong(4, metric.originalBytes());
            ps.setLong(5, metric.optimizedBytes());
            ps.setInt(6, metric.originalLines());
            ps.setInt(7, metric.optimizedLines());
            ps.executeUpdate();
        } catch (SQLException ignored) {
            // Metrics failures must never block or alter Claude hook output.
        }
    }

    @Override
    public GainSummary summary(Instant since, String sessionId) {
        String sql = sessionId == null ? SUMMARY_ALL : SUMMARY_SESSION;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setLong(1, since.toEpochMilli());
            if (sessionId != null) {
                ps.setString(2, sessionId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new GainSummary(rs.getInt(1), rs.getLong(2), rs.getLong(3), rs.getLong(4));
                }
            }
        } catch (SQLException ignored) {
            // Metrics failures must never block or alter Claude hook output.
        }
        return new GainSummary(0, 0, 0, 0);
    }

    @Override
    public List<DailyGain> daily(Instant since) {
        List<DailyGain> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(DAILY)) {
            ps.setLong(1, since.toEpochMilli());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    LocalDate date = LocalDate.parse(rs.getString(1));
                    result.add(new DailyGain(date, rs.getInt(2), rs.getLong(3)));
                }
            }
        } catch (SQLException ignored) {
            // Metrics failures must never block or alter Claude hook output.
        }
        return result;
    }

    @Override
    public List<OptimizationMetric> recent(Instant since, int limit) {
        List<OptimizationMetric> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(RECENT)) {
            ps.setLong(1, since.toEpochMilli());
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new OptimizationMetric(
                            Instant.ofEpochMilli(rs.getLong(1)),
                            rs.getString(2),
                            rs.getString(3),
                            rs.getLong(4),
                            rs.getLong(5),
                            rs.getInt(6),
                            rs.getInt(7)
                    ));
                }
            }
        } catch (SQLException ignored) {
            // Metrics failures must never block or alter Claude hook output.
        }
        return result;
    }

    @Override
    public void purgeOlderThan(Instant cutoff) {
        try (PreparedStatement ps = connection.prepareStatement(PURGE)) {
            ps.setLong(1, cutoff.toEpochMilli());
            ps.executeUpdate();
        } catch (SQLException ignored) {
            // Metrics failures must never block or alter Claude hook output.
        }
    }

    @Override
    public void close() throws SQLException {
        if (connection != null && !connection.isClosed()) {
            connection.close();
        }
    }
}
