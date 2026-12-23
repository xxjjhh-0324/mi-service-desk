package com.xiaomi.dao;

import com.xiaomi.model.Technician;
import com.xiaomi.model.TechnicianCandidate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * technician、technician_skill 表读写（M4 派单用）。
 * 进行中负载 = 名下状态为 ASSIGNED/DIAGNOSING/REPAIRING/WAITING_PARTS 的工单数；
 * 历史完成数 = 名下该服务状态为 COMPLETED/PICKED_UP/CLOSED 的工单数。
 */
public class TechnicianDaoImpl implements TechnicianDao {

    private static final String CANDIDATE_SQL = """
            SELECT t.id, t.display_name, t.max_load, t.last_assigned_at,
                   s.level AS skill_level,
                   COALESCE(c.completed_count, 0) AS completed_count,
                   COALESCE(l.active_load, 0) AS active_load
            FROM technician t
            JOIN technician_skill s ON s.technician_id = t.id AND s.service_type_id = ?
            LEFT JOIN (
                SELECT technician_id, COUNT(*) AS completed_count
                FROM work_order
                WHERE technician_id IS NOT NULL AND service_type_id = ?
                  AND status IN ('COMPLETED', 'PICKED_UP', 'CLOSED')
                GROUP BY technician_id
            ) c ON c.technician_id = t.id
            LEFT JOIN (
                SELECT technician_id, COUNT(*) AS active_load
                FROM work_order
                WHERE technician_id IS NOT NULL
                  AND status IN ('ASSIGNED', 'DIAGNOSING', 'REPAIRING', 'WAITING_PARTS')
                GROUP BY technician_id
            ) l ON l.technician_id = t.id
            WHERE t.store_id = ? AND t.active = 1 AND s.level >= 1
            ORDER BY t.id
            """;

    private final DataSource dataSource;

    public TechnicianDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public List<TechnicianCandidate> findCandidates(long storeId, long serviceTypeId) {
        List<TechnicianCandidate> candidates = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(CANDIDATE_SQL)) {
            statement.setLong(1, serviceTypeId);
            statement.setLong(2, serviceTypeId);
            statement.setLong(3, storeId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    candidates.add(new TechnicianCandidate(
                            rs.getLong("id"),
                            rs.getString("display_name"),
                            rs.getInt("max_load"),
                            rs.getInt("active_load"),
                            rs.getInt("skill_level"),
                            rs.getInt("completed_count"),
                            toLocalDateTime(rs.getTimestamp("last_assigned_at"))));
                }
            }
            return candidates;
        } catch (SQLException e) {
            throw new IllegalStateException("查询派单候选失败", e);
        }
    }

    public Optional<Technician> findById(long id) {
        String sql = "SELECT id, user_id, store_id, display_name, active, max_load, last_assigned_at"
                + " FROM technician WHERE id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new Technician(
                        rs.getLong("id"),
                        rs.getLong("user_id"),
                        rs.getLong("store_id"),
                        rs.getString("display_name"),
                        rs.getBoolean("active"),
                        rs.getInt("max_load"),
                        toLocalDateTime(rs.getTimestamp("last_assigned_at"))));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询技师失败", e);
        }
    }

    public void touchLastAssigned(Connection connection, long technicianId, LocalDateTime at) throws SQLException {
        String sql = "UPDATE technician SET last_assigned_at = ? WHERE id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setTimestamp(1, Timestamp.valueOf(at));
            statement.setLong(2, technicianId);
            statement.executeUpdate();
        }
    }

    public Optional<Long> findIdByUserId(long userId) {
        String sql = "SELECT id FROM technician WHERE user_id = ? AND active = 1";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(rs.getLong("id")) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询技师失败", e);
        }
    }

    private LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }
}