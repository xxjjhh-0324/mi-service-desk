package com.xiaomi.dao;

import com.xiaomi.model.Store;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * store 表读取。
 */
public class StoreDaoImpl implements StoreDao {

    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private final DataSource dataSource;

    public StoreDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public List<Store> findAll() {
        String sql = "SELECT id, name, address, open_time, close_time, slot_minutes FROM store WHERE active = 1 ORDER BY id";
        List<Store> stores = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                stores.add(map(rs));
            }
            return stores;
        } catch (SQLException e) {
            throw new IllegalStateException("查询门店失败", e);
        }
    }

    public Optional<Store> findById(long id) {
        String sql = "SELECT id, name, address, open_time, close_time, slot_minutes FROM store WHERE id = ? AND active = 1";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询门店失败", e);
        }
    }

    private Store map(ResultSet rs) throws SQLException {
        return new Store(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("address"),
                rs.getTime("open_time").toLocalTime().format(HHMM),
                rs.getTime("close_time").toLocalTime().format(HHMM),
                rs.getInt("slot_minutes"));
    }
}