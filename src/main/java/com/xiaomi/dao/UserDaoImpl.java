package com.xiaomi.dao;

import com.xiaomi.model.Role;
import com.xiaomi.model.UserAccount;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

/**
 * user 表读写。
 */
public class UserDaoImpl implements UserDao {

    private final DataSource dataSource;

    public UserDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Optional<UserAccount> findByUsername(String username) {
        String sql = "SELECT id, username, password_hash, display_name, role, active FROM `user` WHERE username = ?";
        return queryOne(sql, username);
    }

    public Optional<UserAccount> findById(long id) {
        String sql = "SELECT id, username, password_hash, display_name, role, active FROM `user` WHERE id = ?";
        return queryOne(sql, id);
    }

    private Optional<UserAccount> queryOne(String sql, Object key) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, key);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new UserAccount(
                        rs.getLong("id"),
                        rs.getString("username"),
                        rs.getString("password_hash"),
                        rs.getString("display_name"),
                        Role.valueOf(rs.getString("role")),
                        rs.getBoolean("active")));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询用户失败", e);
        }
    }
}