package com.xiaomi.dao;

import com.xiaomi.infra.Times;
import com.xiaomi.model.FeedbackView;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

/**
 * feedback 表读写。
 */
public class FeedbackDaoImpl implements FeedbackDao {

    private final DataSource dataSource;

    public FeedbackDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Optional<FeedbackView> findByOrderId(long orderId) {
        String sql = "SELECT id, order_id, rating, comment, created_at FROM feedback WHERE order_id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, orderId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new FeedbackView(
                        rs.getLong("id"),
                        rs.getLong("order_id"),
                        rs.getInt("rating"),
                        rs.getString("comment"),
                        Times.iso(rs.getTimestamp("created_at").toLocalDateTime())));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询评价失败", e);
        }
    }

    public long insert(Connection connection, long orderId, int rating, String comment) throws SQLException {
        String sql = "INSERT INTO feedback (order_id, rating, comment) VALUES (?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, orderId);
            statement.setInt(2, rating);
            if (comment == null) {
                statement.setObject(3, null);
            } else {
                statement.setString(3, comment);
            }
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }
}
