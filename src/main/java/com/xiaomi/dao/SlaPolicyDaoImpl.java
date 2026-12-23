package com.xiaomi.dao;

import com.xiaomi.model.SlaPolicy;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

/**
 * sla_policy 表只读。
 */
public class SlaPolicyDaoImpl implements SlaPolicyDao {

    private final DataSource dataSource;

    public SlaPolicyDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Optional<SlaPolicy> find(long serviceTypeId, String priority) {
        String sql = "SELECT service_type_id, priority, hours, pause_on_waiting_parts"
                + " FROM sla_policy WHERE service_type_id = ? AND priority = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, serviceTypeId);
            statement.setString(2, priority);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new SlaPolicy(
                        rs.getLong("service_type_id"),
                        rs.getString("priority"),
                        rs.getInt("hours"),
                        rs.getBoolean("pause_on_waiting_parts")));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询 SLA 策略失败", e);
        }
    }
}