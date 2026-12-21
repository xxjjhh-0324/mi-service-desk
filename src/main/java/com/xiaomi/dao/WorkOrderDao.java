package com.xiaomi.dao;

import com.xiaomi.model.QueueOrder;
import com.xiaomi.model.SlaScanRow;
import com.xiaomi.model.WorkOrder;
import com.xiaomi.model.WorkOrderEventView;
import com.xiaomi.model.WorkOrderStatus;
import com.xiaomi.model.WorkOrderView;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 工单数据访问接口，JDBC 实现见 WorkOrderDaoImpl。 */
public interface WorkOrderDao {

    Optional<WorkOrder> findById(long id);

    Optional<WorkOrderView> findView(long id);

    List<WorkOrderView> listViews(WorkOrderStatus status, int limit, int offset);

    /** 某个顾客名下的全部工单，按创建时间倒序（顾客进度页 FR-C-05）。 */
    List<WorkOrderView> listViewsByCustomer(long customerId);

    /** 事务内建单（状态 CREATED），serviceTypeId 允许为空（历史预约没带服务类型时）。 */
    long insert(Connection connection, Long appointmentId, long storeId, long customerId,
                Long serviceTypeId, String priority) throws SQLException;

    boolean transition(Connection connection, long id, WorkOrderStatus from, WorkOrderStatus to,
                       LocalDateTime startedAt, LocalDateTime finishedAt) throws SQLException;

    /** 事务内派单/改派：写 technician_id 并改状态（WHERE status = from 作乐观锁），返回是否成功。 */
    boolean assign(Connection connection, long id, long technicianId, WorkOrderStatus from,
                   WorkOrderStatus to) throws SQLException;

    /** 门店里处于 CREATED 的工单，供排队排位（BR-05）。 */
    List<QueueOrder> listQueue(long storeId);

    long insertEvent(Connection connection, long orderId, String eventType, String fromStatus,
                     String toStatus, Long actorId, String note) throws SQLException;

    List<WorkOrderEventView> findEvents(long orderId);

    /** 该工单是否已有某类事件（SLA 预警/超时每档只通知一次）。 */
    boolean hasEvent(long orderId, String eventType);

    /** 事务内写 SLA 截止时间（建单时算好）。 */
    void updateSlaDueAt(Connection connection, long id, LocalDateTime slaDueAt) throws SQLException;

    /** 事务内累加等待备件暂停分钟并顺延截止时间（BR-06）。 */
    void addSlaPause(Connection connection, long id, int pausedMinutes, LocalDateTime newDueAt) throws SQLException;

    /** SLA 扫描输入：未完结且有截止时间的工单（FR-S-01）。 */
    List<SlaScanRow> listSlaScanRows();

    Optional<Long> findTechnicianStoreId(long userId);
}