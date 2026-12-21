package com.xiaomi.dao;

import com.xiaomi.model.Appointment;
import com.xiaomi.model.AppointmentView;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 预约数据访问接口，JDBC 实现见 AppointmentDaoImpl。 */
public interface AppointmentDao {

    Optional<AppointmentView> findView(long id);

    List<AppointmentView> listViewsByUser(long userId);

    /** 全部门店的预约（前台 / 店长 / 管理员），按时段倒序。 */
    List<AppointmentView> listAllViews();

    Optional<Appointment> findById(long id);

    Optional<Appointment> findByRequestId(String requestId);

    Optional<Appointment> findActive(long userId, long storeId, LocalDateTime slotStart);

    long insert(Connection connection, long userId, long storeId, long serviceTypeId, LocalDateTime slotStart,
                int durationMin, String note, String requestId) throws SQLException;

    void delete(Connection connection, long id) throws SQLException;

    boolean markCancelled(Connection connection, long id) throws SQLException;

    boolean markCheckedIn(Connection connection, long id) throws SQLException;

    boolean markClosed(Connection connection, long id) throws SQLException;

    boolean updateSlot(Connection connection, long id, LocalDateTime slotStart, int durationMin) throws SQLException;

    int incrementSlots(Connection connection, long storeId, List<LocalDateTime> slotStarts) throws SQLException;

    int decrementSlots(Connection connection, long storeId, List<LocalDateTime> slotStarts) throws SQLException;

    int countExistingSlots(Connection connection, long storeId, List<LocalDateTime> slotStarts) throws SQLException;
}
