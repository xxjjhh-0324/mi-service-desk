package com.xiaomi.dao;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

/**
 * settings 表只读访问。
 */
public class SettingsDaoImpl implements SettingsDao {

    private final DataSource dataSource;

    public SettingsDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Map<String, String> findAll() {
        String sql = "SELECT setting_key, setting_value FROM settings";
        Map<String, String> values = new HashMap<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                values.put(rs.getString("setting_key"), rs.getString("setting_value"));
            }
            return values;
        } catch (SQLException e) {
            throw new IllegalStateException("查询系统设置失败", e);
        }
    }
}