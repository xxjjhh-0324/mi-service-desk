package com.xiaomi.dao;

import com.xiaomi.model.ServiceType;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * service_type 表读取。
 */
public class ServiceTypeDaoImpl implements ServiceTypeDao {

    private final DataSource dataSource;

    public ServiceTypeDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public List<ServiceType> findAll() {
        String sql = "SELECT id, name, duration_min, sla_hours FROM service_type WHERE active = 1 ORDER BY id";
        List<ServiceType> types = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                types.add(new ServiceType(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getInt("duration_min"),
                        rs.getInt("sla_hours")));
            }
            return types;
        } catch (SQLException e) {
            throw new IllegalStateException("查询服务类型失败", e);
        }
    }

    public Optional<ServiceType> findById(long id) {
        String sql = "SELECT id, name, duration_min, sla_hours FROM service_type WHERE id = ? AND active = 1";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new ServiceType(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getInt("duration_min"),
                        rs.getInt("sla_hours")));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询服务类型失败", e);
        }
    }
}