package com.xiaomi.dao;

import com.xiaomi.model.SlotRow;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * store_slot 表读取。
 */
public class SlotDaoImpl implements SlotDao {

    private final DataSource dataSource;

    public SlotDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public List<SlotRow> findByStoreAndDate(long storeId, LocalDate date) {
        String sql = "SELECT slot_start, capacity, booked FROM store_slot"
                + " WHERE store_id = ? AND slot_start >= ? AND slot_start < ? ORDER BY slot_start";
        List<SlotRow> slots = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, storeId);
            statement.setTimestamp(2, Timestamp.valueOf(date.atStartOfDay()));
            statement.setTimestamp(3, Timestamp.valueOf(date.plusDays(1).atStartOfDay()));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    slots.add(new SlotRow(
                            rs.getTimestamp("slot_start").toLocalDateTime(),
                            rs.getInt("capacity"),
                            rs.getInt("booked")));
                }
            }
            return slots;
        } catch (SQLException e) {
            throw new IllegalStateException("查询时段失败", e);
        }
    }
}