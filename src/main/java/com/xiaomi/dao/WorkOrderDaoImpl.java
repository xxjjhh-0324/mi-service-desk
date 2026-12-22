package com.xiaomi.dao;

import com.xiaomi.infra.Times;
import com.xiaomi.model.QueueOrder;
import com.xiaomi.model.SlaScanRow;
import com.xiaomi.model.WorkOrder;
import com.xiaomi.model.WorkOrderEventView;
import com.xiaomi.model.WorkOrderStatus;
import com.xiaomi.model.WorkOrderView;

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
 * work_order、work_order_event 表读写。
 */
public class WorkOrderDaoImpl implements WorkOrderDao {

    private static final String VIEW_SELECT = """
            SELECT w.id, w.appointment_id, w.store_id, s.name AS store_name,
                   w.service_type_id, st.name AS service_name,
                   w.customer_id, u.display_name AS customer_name,
                   w.technician_id, t.display_name AS technician_name,
                   w.status, w.priority, w.started_at, w.finished_at, w.created_at, w.updated_at,
                   w.sla_due_at, w.sla_paused_minutes,
                   COALESCE(sp.hours, st.sla_hours) AS sla_hours
            FROM work_order w
            JOIN store s ON s.id = w.store_id
            LEFT JOIN service_type st ON st.id = w.service_type_id
            LEFT JOIN sla_policy sp ON sp.service_type_id = w.service_type_id AND sp.priority = w.priority
            JOIN `user` u ON u.id = w.customer_id
            LEFT JOIN technician t ON t.id = w.technician_id
            """;

    private static final String ROW_SELECT = """
            SELECT id, appointment_id, store_id, customer_id, service_type_id, technician_id,
                   status, priority, started_at, finished_at, sla_due_at, created_at, updated_at
            FROM work_order
            """;

    private final DataSource dataSource;

    public WorkOrderDaoImpl(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Optional<WorkOrder> findById(long id) {
        String sql = ROW_SELECT + " WHERE id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询工单失败", e);
        }
    }

    public Optional<WorkOrderView> findView(long id) {
        String sql = VIEW_SELECT + " WHERE w.id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(mapView(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询工单失败", e);
        }
    }

    /** 工单池列表，status 为 null 表示不过滤，按创建时间倒序分页。 */
    public List<WorkOrderView> listViews(WorkOrderStatus status, int limit, int offset) {
        StringBuilder sql = new StringBuilder(VIEW_SELECT);
        if (status != null) {
            sql.append(" WHERE w.status = ?");
        }
        sql.append(" ORDER BY w.created_at DESC, w.id DESC LIMIT ? OFFSET ?");
        List<WorkOrderView> views = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            int index = 1;
            if (status != null) {
                statement.setString(index++, status.name());
            }
            statement.setInt(index++, limit);
            statement.setInt(index, offset);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    views.add(mapView(rs));
                }
            }
            return views;
        } catch (SQLException e) {
            throw new IllegalStateException("查询工单列表失败", e);
        }
    }

    /** 某个顾客名下的全部工单，按创建时间倒序（顾客进度页 FR-C-05）。 */
    public List<WorkOrderView> listViewsByCustomer(long customerId) {
        String sql = VIEW_SELECT + " WHERE w.customer_id = ? ORDER BY w.created_at DESC, w.id DESC";
        List<WorkOrderView> views = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, customerId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    views.add(mapView(rs));
                }
            }
            return views;
        } catch (SQLException e) {
            throw new IllegalStateException("查询顾客工单失败", e);
        }
    }

    /** 事务内建单（状态 CREATED），返回自增主键。 */
    public long insert(Connection connection, Long appointmentId, long storeId, long customerId,
                       Long serviceTypeId, String priority) throws SQLException {
        String sql = "INSERT INTO work_order (appointment_id, store_id, customer_id, service_type_id, status, priority)"
                + " VALUES (?, ?, ?, ?, 'CREATED', ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            if (appointmentId == null) {
                statement.setObject(1, null);
            } else {
                statement.setLong(1, appointmentId);
            }
            statement.setLong(2, storeId);
            statement.setLong(3, customerId);
            if (serviceTypeId == null) {
                statement.setObject(4, null);
            } else {
                statement.setLong(4, serviceTypeId);
            }
            statement.setString(5, priority == null || priority.isBlank() ? "NORMAL" : priority);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }

    /** 事务内派单/改派：写技师并按当前状态校验（WHERE status = from 起乐观锁作用）。 */
    public boolean assign(Connection connection, long id, long technicianId, WorkOrderStatus from,
                          WorkOrderStatus to) throws SQLException {
        String sql = "UPDATE work_order SET technician_id = ?, status = ?, version = version + 1"
                + " WHERE id = ? AND status = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, technicianId);
            statement.setString(2, to.name());
            statement.setLong(3, id);
            statement.setString(4, from.name());
            return statement.executeUpdate() == 1;
        }
    }

    /** 门店里处于 CREATED 的工单，供排队排位（BR-05）。 */
    public List<QueueOrder> listQueue(long storeId) {
        String sql = "SELECT id, priority, promised_at, created_at FROM work_order"
                + " WHERE store_id = ? AND status = 'CREATED' ORDER BY created_at, id";
        List<QueueOrder> queue = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, storeId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    long id = rs.getLong("id");
                    LocalDateTime createdAt = rs.getTimestamp("created_at").toLocalDateTime();
                    queue.add(new QueueOrder(
                            id,
                            orderNo(id, createdAt),
                            rs.getString("priority"),
                            toLocalDateTime(rs.getTimestamp("promised_at")),
                            createdAt));
                }
            }
            return queue;
        } catch (SQLException e) {
            throw new IllegalStateException("查询排队工单失败", e);
        }
    }

    /**
     * 事务内按当前状态推进（WHERE status = from 起乐观锁作用），返回是否更新成功。
     * startedAt / finishedAt 传 null 表示不动对应字段。
     */
    public boolean transition(Connection connection, long id, WorkOrderStatus from, WorkOrderStatus to,
                              LocalDateTime startedAt, LocalDateTime finishedAt) throws SQLException {
        String sql = "UPDATE work_order SET status = ?, version = version + 1,"
                + " started_at = COALESCE(?, started_at), finished_at = COALESCE(?, finished_at)"
                + " WHERE id = ? AND status = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, to.name());
            statement.setTimestamp(2, startedAt == null ? null : Timestamp.valueOf(startedAt));
            statement.setTimestamp(3, finishedAt == null ? null : Timestamp.valueOf(finishedAt));
            statement.setLong(4, id);
            statement.setString(5, from.name());
            return statement.executeUpdate() == 1;
        }
    }

    /** 事务内写一条事件，返回自增主键。 */
    public long insertEvent(Connection connection, long orderId, String eventType, String fromStatus,
                            String toStatus, Long actorId, String note) throws SQLException {
        String sql = "INSERT INTO work_order_event (order_id, event_type, from_status, to_status, actor_id, note)"
                + " VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, orderId);
            statement.setString(2, eventType);
            statement.setString(3, fromStatus);
            statement.setString(4, toStatus);
            if (actorId == null) {
                statement.setObject(5, null);
            } else {
                statement.setLong(5, actorId);
            }
            statement.setString(6, note);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }

    /** 工单时间线，按时间正序。 */
    public List<WorkOrderEventView> findEvents(long orderId) {        String sql = """
                SELECT e.id, e.order_id, e.event_type, e.from_status, e.to_status,
                       e.actor_id, u.display_name AS actor_name, e.note, e.created_at
                FROM work_order_event e
                LEFT JOIN `user` u ON u.id = e.actor_id
                WHERE e.order_id = ?
                ORDER BY e.created_at, e.id
                """;
        List<WorkOrderEventView> events = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, orderId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    long actorId = rs.getLong("actor_id");
                    events.add(new WorkOrderEventView(
                            rs.getLong("id"),
                            rs.getLong("order_id"),
                            rs.getString("event_type"),
                            rs.getString("from_status"),
                            rs.getString("to_status"),
                            rs.wasNull() ? null : actorId,
                            rs.getString("actor_name"),
                            rs.getString("note"),
                            Times.iso(rs.getTimestamp("created_at").toLocalDateTime())));
                }
            }
            return events;
        } catch (SQLException e) {
            throw new IllegalStateException("查询工单事件失败", e);
        }
    }

    /** 该工单是否已有某类事件（SLA 预警/超时每档只通知一次）。 */
    public boolean hasEvent(long orderId, String eventType) {
        String sql = "SELECT COUNT(*) FROM work_order_event WHERE order_id = ? AND event_type = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, orderId);
            statement.setString(2, eventType);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getInt(1) > 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询工单事件失败", e);
        }
    }

    /** 事务内写 SLA 截止时间。 */
    public void updateSlaDueAt(Connection connection, long id, LocalDateTime slaDueAt) throws SQLException {
        String sql = "UPDATE work_order SET sla_due_at = ?, version = version + 1 WHERE id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setTimestamp(1, Timestamp.valueOf(slaDueAt));
            statement.setLong(2, id);
            statement.executeUpdate();
        }
    }

    /** 事务内累加等待备件暂停分钟并顺延截止时间。 */
    public void addSlaPause(Connection connection, long id, int pausedMinutes, LocalDateTime newDueAt)
            throws SQLException {
        String sql = "UPDATE work_order SET sla_paused_minutes = sla_paused_minutes + ?, sla_due_at = ?,"
                + " version = version + 1 WHERE id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, pausedMinutes);
            statement.setTimestamp(2, Timestamp.valueOf(newDueAt));
            statement.setLong(3, id);
            statement.executeUpdate();
        }
    }

    /** SLA 扫描输入：状态未终结且有截止时间的工单，带策略小时数（缺策略用 service_type.sla_hours）。 */
    public List<SlaScanRow> listSlaScanRows() {
        String sql = """
                SELECT w.id, w.status, w.service_type_id, w.priority, w.created_at, w.sla_due_at,
                       COALESCE(sp.hours, st.sla_hours) AS sla_hours,
                       COALESCE(sp.pause_on_waiting_parts, 1) AS pause_on_waiting_parts
                FROM work_order w
                LEFT JOIN service_type st ON st.id = w.service_type_id
                LEFT JOIN sla_policy sp ON sp.service_type_id = w.service_type_id AND sp.priority = w.priority
                WHERE w.sla_due_at IS NOT NULL
                  AND w.status NOT IN ('COMPLETED', 'PICKED_UP', 'CLOSED', 'CANCELLED')
                ORDER BY w.id
                """;
        List<SlaScanRow> rows = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                rows.add(new SlaScanRow(
                        rs.getLong("id"),
                        rs.getString("status"),
                        rs.getLong("service_type_id"),
                        rs.getString("priority"),
                        toLocalDateTime(rs.getTimestamp("sla_due_at")),
                        rs.getInt("sla_hours"),
                        rs.getBoolean("pause_on_waiting_parts")));
            }
            return rows;
        } catch (SQLException e) {
            throw new IllegalStateException("查询 SLA 扫描工单失败", e);
        }
    }

    /** 技师归属的门店，用于「只能操作本店工单」的校验。 */
    public Optional<Long> findTechnicianStoreId(long userId) {
        String sql = "SELECT store_id FROM technician WHERE user_id = ? AND active = 1";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(rs.getLong("store_id")) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询技师失败", e);
        }
    }

    private WorkOrder mapRow(ResultSet rs) throws SQLException {
        long appointmentId = rs.getLong("appointment_id");
        boolean hasAppointment = !rs.wasNull();
        long serviceTypeId = rs.getLong("service_type_id");
        boolean hasServiceType = !rs.wasNull();
        long technicianId = rs.getLong("technician_id");
        boolean hasTechnician = !rs.wasNull();
        return new WorkOrder(
                rs.getLong("id"),
                hasAppointment ? appointmentId : null,
                rs.getLong("store_id"),
                rs.getLong("customer_id"),
                hasServiceType ? serviceTypeId : null,
                hasTechnician ? technicianId : null,
                WorkOrderStatus.valueOf(rs.getString("status")),
                rs.getString("priority"),
                toLocalDateTime(rs.getTimestamp("started_at")),
                toLocalDateTime(rs.getTimestamp("finished_at")),
                toLocalDateTime(rs.getTimestamp("sla_due_at")),
                rs.getTimestamp("created_at").toLocalDateTime(),
                rs.getTimestamp("updated_at").toLocalDateTime());
    }

    private WorkOrderView mapView(ResultSet rs) throws SQLException {
        long id = rs.getLong("id");
        LocalDateTime createdAt = rs.getTimestamp("created_at").toLocalDateTime();
        long appointmentId = rs.getLong("appointment_id");
        boolean hasAppointment = !rs.wasNull();
        long serviceTypeId = rs.getLong("service_type_id");
        boolean hasServiceType = !rs.wasNull();
        long technicianId = rs.getLong("technician_id");
        boolean hasTechnician = !rs.wasNull();
        return new WorkOrderView(
                id,
                orderNo(id, createdAt),
                hasAppointment ? appointmentId : null,
                rs.getLong("store_id"),
                rs.getString("store_name"),
                hasServiceType ? serviceTypeId : null,
                rs.getString("service_name"),
                rs.getLong("customer_id"),
                rs.getString("customer_name"),
                hasTechnician ? technicianId : null,
                rs.getString("technician_name"),
                rs.getString("status"),
                rs.getString("priority"),
                iso(rs.getTimestamp("started_at")),
                iso(rs.getTimestamp("finished_at")),
                Times.iso(createdAt),
                iso(rs.getTimestamp("updated_at")),
                iso(rs.getTimestamp("sla_due_at")),
                rs.getInt("sla_paused_minutes"),
                slaHours(rs));
    }

    /** SLA 小时数可能为空（服务类型缺失时），读列后判空。 */
    private Integer slaHours(ResultSet rs) throws SQLException {
        int hours = rs.getInt("sla_hours");
        return rs.wasNull() ? null : hours;
    }

    /** WO-yyMM-四位序号，由 id 与创建时间推算，不额外存列。 */
    private String orderNo(long id, LocalDateTime createdAt) {
        return String.format("WO-%02d%02d-%04d",
                createdAt.getYear() % 100, createdAt.getMonthValue(), id);
    }

    private LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    private String iso(Timestamp timestamp) {
        return timestamp == null ? null : Times.iso(timestamp.toLocalDateTime());
    }
}
