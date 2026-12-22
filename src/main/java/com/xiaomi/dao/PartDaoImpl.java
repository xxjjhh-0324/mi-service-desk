package com.xiaomi.dao;

import com.xiaomi.infra.Times;
import com.xiaomi.model.OrderPartView;
import com.xiaomi.model.PartStockView;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * part、part_stock、order_part 表读写（BR-07）。
 * 库存变更全部用条件更新保证 qty/reserved 不为负：WHERE 里带上界检查，更新失败即业务不满足。
 */
public class PartDaoImpl implements PartDao {

    private final DataSource dataSource;

    public PartDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Optional<PartStockView> findStock(long storeId, long partId) {
        String sql = """
                SELECT p.id, p.sku, p.name, COALESCE(s.qty, 0) AS qty, COALESCE(s.reserved, 0) AS reserved
                FROM part p
                LEFT JOIN part_stock s ON s.part_id = p.id AND s.store_id = ?
                WHERE p.id = ?
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, storeId);
            statement.setLong(2, partId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new PartStockView(
                        rs.getLong("id"),
                        rs.getString("sku"),
                        rs.getString("name"),
                        rs.getInt("qty"),
                        rs.getInt("reserved")));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询备件库存失败", e);
        }
    }

    /** 门店全部备件库存：没有库存行的备件 qty/reserved 记 0。 */
    public List<PartStockView> listStock(long storeId) {
        String sql = """
                SELECT p.id, p.sku, p.name, COALESCE(s.qty, 0) AS qty, COALESCE(s.reserved, 0) AS reserved
                FROM part p
                LEFT JOIN part_stock s ON s.part_id = p.id AND s.store_id = ?
                ORDER BY p.id
                """;
        List<PartStockView> stocks = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, storeId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    stocks.add(new PartStockView(
                            rs.getLong("id"),
                            rs.getString("sku"),
                            rs.getString("name"),
                            rs.getInt("qty"),
                            rs.getInt("reserved")));
                }
            }
            return stocks;
        } catch (SQLException e) {
            throw new IllegalStateException("查询备件库存失败", e);
        }
    }

    /** 预留：可用量（qty - reserved）不足则不更新。 */
    public boolean reserve(Connection connection, long storeId, long partId, int qty) throws SQLException {
        String sql = "UPDATE part_stock SET reserved = reserved + ?, version = version + 1"
                + " WHERE store_id = ? AND part_id = ? AND qty - reserved >= ?";
        return update(connection, sql, qty, storeId, partId, qty);
    }

    /** 消耗：预留与库存都扣减，不够则不更新。 */
    public boolean consume(Connection connection, long storeId, long partId, int qty) throws SQLException {
        String sql = "UPDATE part_stock SET reserved = reserved - ?, qty = qty - ?, version = version + 1"
                + " WHERE store_id = ? AND part_id = ? AND reserved >= ? AND qty >= ?";
        return update(connection, sql, qty, qty, storeId, partId, qty, qty);
    }

    /** 释放预留：预留不够则不更新。 */
    public boolean release(Connection connection, long storeId, long partId, int qty) throws SQLException {
        String sql = "UPDATE part_stock SET reserved = reserved - ?, version = version + 1"
                + " WHERE store_id = ? AND part_id = ? AND reserved >= ?";
        return update(connection, sql, qty, storeId, partId, qty);
    }

    public long insertOrderPart(Connection connection, long orderId, long partId, int qty, String status)
            throws SQLException {
        String sql = "INSERT INTO order_part (order_id, part_id, qty, status) VALUES (?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, orderId);
            statement.setLong(2, partId);
            statement.setInt(3, qty);
            statement.setString(4, status);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }

    public List<OrderPartView> listOrderParts(long orderId) {
        String sql = """
                SELECT op.id, op.order_id, op.part_id, p.sku, p.name, op.qty, op.status, op.created_at
                FROM order_part op
                JOIN part p ON p.id = op.part_id
                WHERE op.order_id = ?
                ORDER BY op.created_at, op.id
                """;
        List<OrderPartView> parts = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, orderId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    parts.add(new OrderPartView(
                            rs.getLong("id"),
                            rs.getLong("order_id"),
                            rs.getLong("part_id"),
                            rs.getString("sku"),
                            rs.getString("name"),
                            rs.getInt("qty"),
                            rs.getString("status"),
                            Times.iso(rs.getTimestamp("created_at").toLocalDateTime())));
                }
            }
            return parts;
        } catch (SQLException e) {
            throw new IllegalStateException("查询工单备件失败", e);
        }
    }

    private boolean update(Connection connection, String sql, Object... args) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                statement.setObject(i + 1, args[i]);
            }
            return statement.executeUpdate() == 1;
        }
    }
}