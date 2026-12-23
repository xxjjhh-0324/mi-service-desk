package com.xiaomi.service;

import com.xiaomi.dao.AppointmentDao;
import com.xiaomi.dao.ServiceTypeDao;
import com.xiaomi.dao.StoreDao;
import com.xiaomi.dao.UserDao;
import com.xiaomi.dao.WorkOrderDao;
import com.xiaomi.infra.Times;
import com.xiaomi.infra.Tx;
import com.xiaomi.model.Appointment;
import com.xiaomi.model.AppointmentStatus;
import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.Role;
import com.xiaomi.model.UserAccount;
import com.xiaomi.model.WorkOrder;
import com.xiaomi.model.WorkOrderEventView;
import com.xiaomi.model.WorkOrderStatus;
import com.xiaomi.model.WorkOrderView;
import com.xiaomi.sla.BusinessCalendar;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import com.xiaomi.dao.AppointmentDaoImpl;
import com.xiaomi.dao.ServiceTypeDaoImpl;
import com.xiaomi.dao.StoreDaoImpl;
import com.xiaomi.dao.UserDaoImpl;
import com.xiaomi.dao.WorkOrderDaoImpl;

/**
 * 签到建单、工单状态机、时间线。
 * 流转合法性由 {@link WorkOrderStatus#next()} 判定，非法流转 409；每次流转写 work_order_event。
 */
public class WorkOrderServiceImpl implements WorkOrderService {

    private static final Set<Role> CHECK_IN_ROLES = Set.of(Role.FRONT_DESK, Role.MANAGER, Role.ADMIN);
    private static final Set<Role> STAFF_ROLES = Set.of(Role.TECHNICIAN, Role.FRONT_DESK, Role.MANAGER, Role.ADMIN);
    private static final int NOTE_MAX_LENGTH = 500;
    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 200;

    private final DataSource dataSource;
    private final AppointmentDao appointmentDao;
    private final WorkOrderDao workOrderDao;
    private final StoreDao storeDao;
    private final ServiceTypeDao serviceTypeDao;
    private final UserDao userDao;
    private final SlaService slaService;

    public WorkOrderServiceImpl(DataSource dataSource) {
        this.dataSource = dataSource;
        this.appointmentDao = new AppointmentDaoImpl(dataSource);
        this.workOrderDao = new WorkOrderDaoImpl(dataSource);
        this.storeDao = new StoreDaoImpl(dataSource);
        this.serviceTypeDao = new ServiceTypeDaoImpl(dataSource);
        this.userDao = new UserDaoImpl(dataSource);
        this.slaService = new SlaServiceImpl(dataSource);
    }

    /** 签到并建单：预约 BOOKED → CHECKED_IN，同时建 CREATED 工单。 */
    public WorkOrderView checkIn(CurrentUser user, long appointmentId) {
        if (!CHECK_IN_ROLES.contains(user.role())) {
            throw ApiException.forbidden("只有前台可以签到");
        }
        Appointment appointment = appointmentDao.findById(appointmentId)
                .orElseThrow(() -> ApiException.notFound("预约不存在"));
        if (appointment.status() == AppointmentStatus.CHECKED_IN) {
            throw ApiException.conflict("该预约已签到");
        }
        if (appointment.status() != AppointmentStatus.BOOKED) {
            throw ApiException.conflict("当前状态不可签到");
        }
        long orderId = Tx.run(dataSource, connection -> {
            if (!appointmentDao.markCheckedIn(connection, appointmentId)) {
                throw ApiException.conflict("签到失败，预约状态已变化");
            }
            LocalDateTime now = LocalDateTime.now(Times.ZONE);
            long id = workOrderDao.insert(connection, appointmentId, appointment.storeId(), appointment.userId(),
                    appointment.serviceTypeId(), "NORMAL");
            writeSlaDueAt(connection, id, appointment.serviceTypeId(), "NORMAL", now);
            workOrderDao.insertEvent(connection, id, "STATUS", null, "CREATED", user.id(), "预约签到，建工单");
            return id;
        });
        return view(orderId);
    }

    /** walk-in 建单（FR-F-02）：到店顾客没有预约，前台直接建单。 */
    public WorkOrderView createWalkIn(CurrentUser user, WalkInCommand command) {
        if (!CHECK_IN_ROLES.contains(user.role())) {
            throw ApiException.forbidden("只有前台可以 walk-in 建单");
        }
        if (command == null) {
            throw ApiException.badRequest("storeId、customerId、serviceTypeId 都不能为空");
        }
        if (storeDao.findById(command.storeId()).isEmpty()) {
            throw ApiException.notFound("门店不存在");
        }
        if (serviceTypeDao.findById(command.serviceTypeId()).isEmpty()) {
            throw ApiException.notFound("服务类型不存在");
        }
        UserAccount customer = userDao.findById(command.customerId())
                .orElseThrow(() -> ApiException.notFound("顾客不存在"));
        if (customer.role() != Role.CUSTOMER) {
            throw ApiException.badRequest("所选账号不是顾客");
        }
        String priority = command.priority() == null || command.priority().isBlank()
                ? "NORMAL" : command.priority().trim().toUpperCase();
        if (!Set.of("NORMAL", "URGENT", "REWORK").contains(priority)) {
            throw ApiException.badRequest("优先级只能是 NORMAL、URGENT 或 REWORK");
        }
        String note = normalizeNote(command.note());
        long orderId = Tx.run(dataSource, connection -> {
            LocalDateTime now = LocalDateTime.now(Times.ZONE);
            long id = workOrderDao.insert(connection, null, command.storeId(), command.customerId(),
                    command.serviceTypeId(), priority);
            writeSlaDueAt(connection, id, command.serviceTypeId(), priority, now);
            workOrderDao.insertEvent(connection, id, "STATUS", null, "CREATED", user.id(),
                    "walk-in 建单" + (note == null ? "" : "：" + note));
            return id;
        });
        return view(orderId);
    }

    /** 工单池，员工可见，可按状态过滤并分页。 */
    public List<WorkOrderView> list(CurrentUser user, String statusText, Integer limit, Integer offset) {
        if (!STAFF_ROLES.contains(user.role())) {
            throw ApiException.forbidden("只有员工可以查看工单池");
        }
        WorkOrderStatus status = statusText == null || statusText.isBlank()
                ? null : parseStatus(statusText, "状态不合法");
        int size = limit == null ? DEFAULT_LIMIT : limit;
        if (size < 1 || size > MAX_LIMIT) {
            throw ApiException.badRequest("limit 必须在 1 到 " + MAX_LIMIT + " 之间");
        }
        int from = offset == null || offset < 0 ? 0 : offset;
        return workOrderDao.listViews(status, size, from);
    }

    /** 顾客自己的工单（进度页 FR-C-05），只对 CUSTOMER 开放。 */
    public List<WorkOrderView> listMine(CurrentUser user) {
        if (user.role() != Role.CUSTOMER) {
            throw ApiException.forbidden("只有顾客可以查看自己的工单列表");
        }
        return workOrderDao.listViewsByCustomer(user.id());
    }

    /** 工单详情，员工或本单顾客可见。 */
    public WorkOrderView detail(CurrentUser user, long id) {
        WorkOrder order = workOrderDao.findById(id)
                .orElseThrow(() -> ApiException.notFound("工单不存在"));
        requireCanView(user, order);
        return view(id);
    }

    /** 工单时间线，员工或本单顾客可见。 */
    public List<WorkOrderEventView> timeline(CurrentUser user, long id) {
        WorkOrder order = workOrderDao.findById(id)
                .orElseThrow(() -> ApiException.notFound("工单不存在"));
        requireCanView(user, order);
        return workOrderDao.findEvents(id);
    }

    /** 状态流转。 */
    public WorkOrderView transition(CurrentUser user, long id, String toText, String note) {
        WorkOrderStatus to = parseStatus(toText, "目标状态不合法");
        WorkOrder order = workOrderDao.findById(id)
                .orElseThrow(() -> ApiException.notFound("工单不存在"));
        requireCanOperate(user, order);
        WorkOrderStatus from = order.status();
        if (to == WorkOrderStatus.CANCELLED) {
            if (from != WorkOrderStatus.CREATED && from != WorkOrderStatus.ASSIGNED) {
                throw ApiException.conflict("已进入诊断，不能取消");
            }
            if (note == null || note.isBlank()) {
                throw ApiException.badRequest("取消需要填写原因");
            }
        }
        if (!from.next().contains(to)) {
            throw ApiException.conflict("非法状态流转：" + from + " 不能到 " + to);
        }
        String trimmedNote = normalizeNote(note);
        LocalDateTime now = LocalDateTime.now(Times.ZONE);
        LocalDateTime startedAt = to == WorkOrderStatus.DIAGNOSING ? now : null;
        LocalDateTime finishedAt = to == WorkOrderStatus.COMPLETED ? now : null;
        // BR-06：等待备件按策略暂停计时，恢复时顺延 sla_due_at 并累加 sla_paused_minutes
        long pausedMinutes = 0;
        LocalDateTime newDueAt = null;
        if (from == WorkOrderStatus.WAITING_PARTS
                && slaService.pausesOnWaitingParts(order.serviceTypeId(), order.priority())) {
            LocalDateTime pausedFrom = lastWaitingPartsEnter(id, order);
            pausedMinutes = BusinessCalendar.businessMinutesBetween(pausedFrom, now);
            if (pausedMinutes > 0 && order.slaDueAt() != null) {
                newDueAt = BusinessCalendar.addBusinessMinutes(order.slaDueAt(), pausedMinutes);
            }
        }
        String pauseNote = pausedMinutes > 0 ? "；等待备件暂停 " + pausedMinutes + " 分钟，SLA 顺延" : "";
        long finalPausedMinutes = pausedMinutes;
        LocalDateTime finalNewDueAt = newDueAt;
        Tx.run(dataSource, connection -> {
            if (finalPausedMinutes > 0) {
                workOrderDao.addSlaPause(connection, id, (int) finalPausedMinutes,
                        finalNewDueAt == null ? now : finalNewDueAt);
            }
            if (!workOrderDao.transition(connection, id, from, to, startedAt, finishedAt)) {
                throw ApiException.conflict("操作失败，工单状态已变化");
            }
            workOrderDao.insertEvent(connection, id, "STATUS", from.name(), to.name(), user.id(),
                    trimmedNote == null ? (pauseNote.isEmpty() ? null : pauseNote.substring(1)) : trimmedNote + pauseNote);
            if (to == WorkOrderStatus.CLOSED && order.appointmentId() != null) {
                appointmentDao.markClosed(connection, order.appointmentId());
            }
            return null;
        });
        return view(id);
    }

    /** 进入 WAITING_PARTS 的时间，取时间线里最后一条该状态事件；没有则退回工单创建时间。 */
    private LocalDateTime lastWaitingPartsEnter(long id, WorkOrder order) {
        return workOrderDao.findEvents(id).stream()
                .filter(event -> "WAITING_PARTS".equals(event.toStatus()))
                .map(event -> Times.parse(event.createdAt()))
                .max(java.time.LocalDateTime::compareTo)
                .orElse(order.createdAt());
    }

    /** 建单时算 SLA 截止时间（BR-06），算不出（无服务类型/策略）就不写。 */
    private void writeSlaDueAt(java.sql.Connection connection, long id, Long serviceTypeId,
                               String priority, LocalDateTime createdAt) throws java.sql.SQLException {
        LocalDateTime dueAt = slaService.dueAt(serviceTypeId, priority, createdAt);
        if (dueAt != null) {
            workOrderDao.updateSlaDueAt(connection, id, dueAt);
        }
    }

    private WorkOrderView view(long id) {
        return workOrderDao.findView(id)
                .orElseThrow(() -> ApiException.notFound("工单不存在"));
    }

    /** 顾客只能看自己的单；员工都能看。 */
    private void requireCanView(CurrentUser user, WorkOrder order) {
        if (user.role() == Role.CUSTOMER && order.customerId() != user.id()) {
            throw ApiException.forbidden("只能查看自己的工单");
        }
    }

    /** 顾客不能操作工单；技师只能操作本店的单；前台/店长/管理员不限。 */
    private void requireCanOperate(CurrentUser user, WorkOrder order) {
        if (user.role() == Role.CUSTOMER) {
            throw ApiException.forbidden("顾客不能操作工单");
        }
        if (user.role() == Role.TECHNICIAN) {
            long storeId = workOrderDao.findTechnicianStoreId(user.id())
                    .orElseThrow(() -> ApiException.forbidden("只能操作本店的工单"));
            if (storeId != order.storeId()) {
                throw ApiException.forbidden("只能操作本店的工单");
            }
        }
    }

    private WorkOrderStatus parseStatus(String text, String message) {
        if (text == null || text.isBlank()) {
            throw ApiException.badRequest(message);
        }
        try {
            return WorkOrderStatus.valueOf(text.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(message);
        }
    }

    private String normalizeNote(String note) {
        if (note == null) {
            return null;
        }
        String trimmed = note.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > NOTE_MAX_LENGTH) {
            throw ApiException.badRequest("备注不能超过 " + NOTE_MAX_LENGTH + " 字");
        }
        return trimmed;
    }
}
