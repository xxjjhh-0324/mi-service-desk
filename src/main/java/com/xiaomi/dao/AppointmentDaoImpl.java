package com.xiaomi.dao;

import com.xiaomi.infra.Times;
import com.xiaomi.model.Appointment;
import com.xiaomi.model.AppointmentStatus;
import com.xiaomi.model.AppointmentView;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * appointment 表读写，以及事务内对 store_slot.booked 的条件增减。
 */
public class AppointmentDaoImpl implements AppointmentDao {

    private static final String VIEW_SELECT = """
            SELECT a.id, a.user_id, a.store_id, s.name AS store_name, a.service_type_id, st.name AS service_name,
                   a.slot_start, a.duration_min, a.status, a.note, a.request_id, a.created_at
            FROM appointment a
            JOIN store s ON s.id = a.store_id
            JOIN service_type st ON st.id = a.service_type_id
            """;

    private final DataSource dataSource;

    public AppointmentDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Optional<AppointmentView> findView(long id) {
        String sql = VIEW_SELECT + " WHERE a.id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(mapView(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询预约失败", e);
        }
    }

    public List<AppointmentView> listViewsByUser(long userId) {
        String sql = VIEW_SELECT + " WHERE a.user_id = ? ORDER BY a.slot_start DESC";
        List<AppointmentView> views = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    views.add(mapView(rs));
                }
            }
            return views;
        } catch (SQLException e) {
            throw new IllegalStateException("查询预约列表失败", e);
        }
    }

    public List<AppointmentView> listAllViews() {
        String sql = VIEW_SELECT + " ORDER BY a.slot_start DESC";
        List<AppointmentView> views = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                views.add(mapView(rs));
            }
            return views;
        } catch (SQLException e) {
            throw new IllegalStateException("查询预约列表失败", e);
        }
    }

    public Optional<Appointment> findById(long id) {
        String sql = "SELECT id, user_id, store_id, service_type_id, slot_start, duration_min, status, note, request_id, created_at"
                + " FROM appointment WHERE id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询预约失败", e);
        }
    }

    public Optional<Appointment> findByRequestId(String requestId) {
        String sql = "SELECT id, user_id, store_id, service_type_id, slot_start, duration_min, status, note, request_id, created_at"
                + " FROM appointment WHERE request_id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, requestId);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询预约失败", e);
        }
    }

    /** 同一用户同一门店同时段的有效预约（BOOKED / CHECKED_IN）。 */
    public Optional<Appointment> findActive(long userId, long storeId, LocalDateTime slotStart) {
        String sql = "SELECT id, user_id, store_id, service_type_id, slot_start, duration_min, status, note, request_id, created_at"
                + " FROM appointment WHERE user_id = ? AND store_id = ? AND slot_start = ? AND status IN ('BOOKED','CHECKED_IN')";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, storeId);
            statement.setTimestamp(3, Timestamp.valueOf(slotStart));
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询预约失败", e);
        }
    }

    /** 事务内插入预约，返回自增主键。 */
    public long insert(Connection connection, long userId, long storeId, long serviceTypeId, LocalDateTime slotStart,
                       int durationMin, String note, String requestId) throws SQLException {
        String sql = "INSERT INTO appointment (user_id, store_id, service_type_id, slot_start, duration_min, status, note, request_id)"
                + " VALUES (?, ?, ?, ?, ?, 'BOOKED', ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, userId);
            statement.setLong(2, storeId);
            statement.setLong(3, serviceTypeId);
            statement.setTimestamp(4, Timestamp.valueOf(slotStart));
            statement.setInt(5, durationMin);
            statement.setString(6, note);
            statement.setString(7, requestId);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }

    /** 事务内删掉预约，用于并发冲突后的补偿回滚。 */
    public void delete(Connection connection, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM appointment WHERE id = ?")) {
            statement.setLong(1, id);
            statement.executeUpdate();
        }
    }

    public boolean markCancelled(Connection connection, long id) throws SQLException {
        String sql = "UPDATE appointment SET status = 'CANCELLED' WHERE id = ? AND status = 'BOOKED'";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            return statement.executeUpdate() == 1;
        }
    }

    /** 签到：BOOKED → CHECKED_IN。 */
    public boolean markCheckedIn(Connection connection, long id) throws SQLException {
        String sql = "UPDATE appointment SET status = 'CHECKED_IN' WHERE id = ? AND status = 'BOOKED'";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            return statement.executeUpdate() == 1;
        }
    }

    /** 工单关单：CHECKED_IN → CLOSED。 */
    public boolean markClosed(Connection connection, long id) throws SQLException {
        String sql = "UPDATE appointment SET status = 'CLOSED' WHERE id = ? AND status = 'CHECKED_IN'";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean updateSlot(Connection connection, long id, LocalDateTime slotStart, int durationMin) throws SQLException {
        String sql = "UPDATE appointment SET slot_start = ?, duration_min = ? WHERE id = ? AND status = 'BOOKED'";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setTimestamp(1, Timestamp.valueOf(slotStart));
            statement.setInt(2, durationMin);
            statement.setLong(3, id);
            return statement.executeUpdate() == 1;
        }
    }

    /** 给覆盖的时段各加 1，已满的时段不会被更新。返回实际更新行数。 */
    public int incrementSlots(Connection connection, long storeId, List<LocalDateTime> slotStarts) throws SQLException {
        String sql = "UPDATE store_slot SET booked = booked + 1"
                + " WHERE store_id = ? AND slot_start IN (" + placeholders(slotStarts.size()) + ") AND booked < capacity";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, storeId);
            bindStarts(statement, 2, slotStarts);
            return statement.executeUpdate();
        }
    }

    /** 给覆盖的时段各减 1，不会减到负数。 */
    public int decrementSlots(Connection connection, long storeId, List<LocalDateTime> slotStarts) throws SQLException {
        String sql = "UPDATE store_slot SET booked = booked - 1"
                + " WHERE store_id = ? AND slot_start IN (" + placeholders(slotStarts.size()) + ") AND booked > 0";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, storeId);
            bindStarts(statement, 2, slotStarts);
            return statement.executeUpdate();
        }
    }

    /** 这些时段的记录是否都存在（营业时间内）。 */
    public int countExistingSlots(Connection connection, long storeId, List<LocalDateTime> slotStarts) throws SQLException {
        String sql = "SELECT COUNT(*) FROM store_slot WHERE store_id = ? AND slot_start IN ("
                + placeholders(slotStarts.size()) + ")";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, storeId);
            bindStarts(statement, 2, slotStarts);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private void bindStarts(PreparedStatement statement, int startIndex, List<LocalDateTime> slotStarts) throws SQLException {
        int index = startIndex;
        for (LocalDateTime slotStart : slotStarts) {
            statement.setTimestamp(index++, Timestamp.valueOf(slotStart));
        }
    }

    private String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }

    private Appointment mapRow(ResultSet rs) throws SQLException {
        return new Appointment(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getLong("store_id"),
                rs.getLong("service_type_id"),
                rs.getTimestamp("slot_start").toLocalDateTime(),
                rs.getInt("duration_min"),
                AppointmentStatus.valueOf(rs.getString("status")),
                rs.getString("note"),
                rs.getString("request_id"),
                rs.getTimestamp("created_at").toLocalDateTime());
    }

    private AppointmentView mapView(ResultSet rs) throws SQLException {
        LocalDateTime start = rs.getTimestamp("slot_start").toLocalDateTime();
        int duration = rs.getInt("duration_min");
        return new AppointmentView(
                rs.getLong("id"),
                rs.getLong("store_id"),
                rs.getString("store_name"),
                rs.getLong("service_type_id"),
                rs.getString("service_name"),
                Times.iso(start),
                Times.iso(start.plusMinutes(duration)),
                duration,
                rs.getString("status"),
                rs.getString("note"),
                Times.iso(rs.getTimestamp("created_at").toLocalDateTime()));
    }
}