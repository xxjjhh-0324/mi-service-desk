package com.xiaomi.dao;

import com.xiaomi.model.DashboardOrderRow;
import com.xiaomi.model.Technician;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 指标看板的只读查询：全部按时间窗口聚合，不改库。
 */
public class DashboardDaoImpl implements DashboardDao {

    private final DataSource dataSource;

    public DashboardDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public List<DashboardOrderRow> findOrdersCreatedBetween(LocalDateTime from, LocalDateTime to) {
        String sql = """
                SELECT w.id, w.technician_id, w.status, w.created_at, w.started_at, w.finished_at, w.sla_due_at,
                       EXISTS (SELECT 1 FROM work_order_event e
                               WHERE e.order_id = w.id AND e.to_status = 'WAITING_PARTS') AS shortage
                FROM work_order w
                WHERE w.created_at >= ? AND w.created_at < ?
                ORDER BY w.id
                """;
        List<DashboardOrderRow> orders = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setTimestamp(1, Timestamp.valueOf(from));
            statement.setTimestamp(2, Timestamp.valueOf(to));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    long technicianId = rs.getLong("technician_id");
                    orders.add(new DashboardOrderRow(
                            rs.getLong("id"),
                            rs.wasNull() ? null : technicianId,
                            rs.getString("status"),
                            toLocalDateTime(rs.getTimestamp("created_at")),
                            toLocalDateTime(rs.getTimestamp("started_at")),
                            toLocalDateTime(rs.getTimestamp("finished_at")),
                            toLocalDateTime(rs.getTimestamp("sla_due_at")),
                            rs.getBoolean("shortage")));
                }
            }
            return orders;
        } catch (SQLException e) {
            throw new IllegalStateException("查询当日工单失败", e);
        }
    }

    public List<Technician> findActiveTechnicians() {
        String sql = "SELECT id, user_id, store_id, display_name, active, max_load, last_assigned_at"
                + " FROM technician WHERE active = 1 ORDER BY id";
        List<Technician> technicians = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                technicians.add(new Technician(
                        rs.getLong("id"),
                        rs.getLong("user_id"),
                        rs.getLong("store_id"),
                        rs.getString("display_name"),
                        rs.getBoolean("active"),
                        rs.getInt("max_load"),
                        toLocalDateTime(rs.getTimestamp("last_assigned_at"))));
            }
            return technicians;
        } catch (SQLException e) {
            throw new IllegalStateException("查询在岗技师失败", e);
        }
    }

    public Map<Long, Integer> countOrdersByTechnician(LocalDateTime from, LocalDateTime to) {
        String sql = """
                SELECT technician_id, COUNT(*) AS cnt
                FROM work_order
                WHERE created_at >= ? AND created_at < ? AND technician_id IS NOT NULL
                GROUP BY technician_id
                """;
        Map<Long, Integer> counts = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setTimestamp(1, Timestamp.valueOf(from));
            statement.setTimestamp(2, Timestamp.valueOf(to));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    counts.put(rs.getLong("technician_id"), rs.getInt("cnt"));
                }
            }
            return counts;
        } catch (SQLException e) {
            throw new IllegalStateException("统计技师承接工单数失败", e);
        }
    }

    private static LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }
}
