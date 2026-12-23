package com.xiaomi.service;

import com.xiaomi.dao.AppointmentDao;
import com.xiaomi.dao.ServiceTypeDao;
import com.xiaomi.dao.StoreDao;
import com.xiaomi.infra.Times;
import com.xiaomi.infra.Tx;
import com.xiaomi.model.Appointment;
import com.xiaomi.model.AppointmentStatus;
import com.xiaomi.model.AppointmentView;
import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.Role;
import com.xiaomi.model.ServiceType;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import com.xiaomi.dao.AppointmentDaoImpl;
import com.xiaomi.dao.StoreDaoImpl;
import com.xiaomi.dao.ServiceTypeDaoImpl;

/**
 * 预约：创建、取消、改约、查询。
 * 防超卖靠事务内对每个覆盖时段做条件更新 booked + 1 WHERE booked < capacity，任一失败整体回滚。
 */
public class AppointmentServiceImpl implements AppointmentService {

    private static final int SLOT_MINUTES = 30;
    private static final int WINDOW_DAYS = 7;
    private static final Duration CANCEL_CUTOFF = Duration.ofHours(2);
    private static final Set<Role> STAFF_CAN_CANCEL = Set.of(Role.FRONT_DESK, Role.MANAGER, Role.ADMIN);
    private static final int NOTE_MAX_LENGTH = 500;

    private final DataSource dataSource;
    private final AppointmentDao appointmentDao;
    private final StoreDao storeDao;
    private final ServiceTypeDao serviceTypeDao;

    public AppointmentServiceImpl(DataSource dataSource) {
        this.dataSource = dataSource;
        this.appointmentDao = new AppointmentDaoImpl(dataSource);
        this.storeDao = new StoreDaoImpl(dataSource);
        this.serviceTypeDao = new ServiceTypeDaoImpl(dataSource);
    }

    public AppointmentView create(CurrentUser user, CreateCommand command, String idempotencyKey) {
        if (user.role() != Role.CUSTOMER) {
            throw ApiException.forbidden("只有顾客可以自助预约");
        }
        String requestId = normalizeKey(idempotencyKey);
        if (requestId != null) {
            Optional<Appointment> existing = findByRequestIdEventually(requestId);
            if (existing.isPresent()) {
                return view(existing.get().id());
            }
        }

        storeDao.findById(command.storeId())
                .orElseThrow(() -> ApiException.notFound("门店不存在"));
        ServiceType service = serviceTypeDao.findById(command.serviceTypeId())
                .orElseThrow(() -> ApiException.notFound("服务类型不存在"));

        LocalDateTime start = parseStart(command.slotStart());
        if (!start.isAfter(LocalDateTime.now(Times.ZONE))) {
            throw ApiException.badRequest("只能预约未来时段");
        }
        String note = normalizeNote(command.note());
        int duration = service.durationMin();
        List<LocalDateTime> covered = coveredSlots(start, duration);

        Optional<Appointment> active = appointmentDao.findActive(user.id(), command.storeId(), start);
        if (active.isPresent()) {
            if (requestId != null && requestId.equals(active.get().requestId())) {
                return view(active.get().id());
            }
            if (requestId != null) {
                // 同一 key 的并发请求可能正被另一线程插入（尚未提交，findActive 可能看不到）；
                // 以幂等键为唯一裁决依据：等它提交后按 key 返回同一单。
                Optional<Appointment> byKey = findByRequestIdEventually(requestId);
                if (byKey.isPresent()) {
                    return view(byKey.get().id());
                }
            }
            throw ApiException.conflict("你在该门店这个时段已有预约");
        }

        long appointmentId;
        try {
            appointmentId = Tx.run(dataSource, connection -> {
                int existingSlots = appointmentDao.countExistingSlots(connection, command.storeId(), covered);
                if (existingSlots != covered.size()) {
                    throw ApiException.badRequest("该时段超出营业时间");
                }
                int updated = appointmentDao.incrementSlots(connection, command.storeId(), covered);
                if (updated != covered.size()) {
                    throw ApiException.conflict("时段已满");
                }
                return appointmentDao.insert(connection, user.id(), command.storeId(), command.serviceTypeId(),
                        start, duration, note, requestId);
            });
        } catch (IllegalStateException e) {
            if (requestId != null && isDuplicateKey(e)) {
                // 并发下同一个 Idempotency-Key 撞了唯一索引：等一等插入方提交后返回那一单
                Optional<Appointment> existing = findByRequestIdEventually(requestId);
                if (existing.isPresent()) {
                    return view(existing.get().id());
                }
            }
            throw e;
        } catch (ApiException e) {
            // 同一 key 的并发请求走到这里时（如被 findActive 判定重复），另一线程可能已建好这单：
            // 等一等再按 key 查，命中则返回同一单；确实不是同一 key 的重复预约才照常抛出。
            if (requestId != null) {
                Optional<Appointment> existing = findByRequestIdEventually(requestId);
                if (existing.isPresent()) {
                    return view(existing.get().id());
                }
            }
            throw e;
        }
        return view(appointmentId);
    }

    /**
     * 按幂等键短轮询（最长约 1 秒）。并发插入未提交时，普通 SELECT 可能撞间隙锁/死锁被数据库回滚
     * （SQLState 40001/40P01），这类瞬时异常当作“还没看到”，继续等；其它异常照常抛。
     */
    private Optional<Appointment> findByRequestIdEventually(String requestId) {
        for (int attempt = 0; attempt < 40; attempt++) {
            try {
                Optional<Appointment> existing = appointmentDao.findByRequestId(requestId);
                if (existing.isPresent()) {
                    return existing;
                }
            } catch (IllegalStateException e) {
                if (!isTransientContention(e)) {
                    throw e;
                }
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    /** 并发事务争抢产生的瞬时错误：死锁（40P01）或锁等待超时/序列化失败（40001），含 Hikari 包裹的 cause。 */
    private boolean isTransientContention(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof SQLException sqlException
                    && ("40001".equals(sqlException.getSQLState()) || "40P01".equals(sqlException.getSQLState()))) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    public List<AppointmentView> myAppointments(CurrentUser user) {
        if (STAFF_CAN_CANCEL.contains(user.role())) {
            return appointmentDao.listAllViews();
        }
        return appointmentDao.listViewsByUser(user.id());
    }

    public AppointmentView detail(CurrentUser user, long id) {
        Appointment appointment = appointmentDao.findById(id)
                .orElseThrow(() -> ApiException.notFound("预约不存在"));
        requireOwnerOrStaff(user, appointment);
        return view(id);
    }

    public AppointmentView cancel(CurrentUser user, long id) {
        Appointment appointment = appointmentDao.findById(id)
                .orElseThrow(() -> ApiException.notFound("预约不存在"));
        requireAbleToChange(user, appointment);
        if (appointment.status() != AppointmentStatus.BOOKED) {
            throw ApiException.conflict("当前状态不可取消");
        }
        checkChangeWindow(user, appointment);

        Tx.run(dataSource, connection -> {
            if (!appointmentDao.markCancelled(connection, id)) {
                throw ApiException.conflict("取消失败，预约状态已变化");
            }
            appointmentDao.decrementSlots(connection, appointment.storeId(),
                    coveredSlots(appointment.slotStart(), appointment.durationMin()));
            return null;
        });
        return view(id);
    }

    public AppointmentView reschedule(CurrentUser user, long id, String newSlotStart) {
        Appointment appointment = appointmentDao.findById(id)
                .orElseThrow(() -> ApiException.notFound("预约不存在"));
        requireAbleToChange(user, appointment);
        if (appointment.status() != AppointmentStatus.BOOKED) {
            throw ApiException.conflict("当前状态不可改约");
        }
        checkChangeWindow(user, appointment);

        LocalDateTime newStart = parseStart(newSlotStart);
        if (!newStart.isAfter(LocalDateTime.now(Times.ZONE))) {
            throw ApiException.badRequest("只能改到未来时段");
        }
        if (newStart.equals(appointment.slotStart())) {
            throw ApiException.badRequest("新时段和原时段相同");
        }
        int duration = appointment.durationMin();
        List<LocalDateTime> newCovered = coveredSlots(newStart, duration);
        List<LocalDateTime> oldCovered = coveredSlots(appointment.slotStart(), duration);

        Optional<Appointment> duplicated = appointmentDao.findActive(user.id(), appointment.storeId(), newStart);
        if (duplicated.isPresent() && duplicated.get().id() != id) {
            throw ApiException.conflict("你在该门店这个时段已有预约");
        }

        Tx.run(dataSource, connection -> {
            int existingSlots = appointmentDao.countExistingSlots(connection, appointment.storeId(), newCovered);
            if (existingSlots != newCovered.size()) {
                throw ApiException.badRequest("目标时段超出营业时间");
            }
            // 先锁新时段，再释放旧时段
            int updated = appointmentDao.incrementSlots(connection, appointment.storeId(), newCovered);
            if (updated != newCovered.size()) {
                throw ApiException.conflict("目标时段已满");
            }
            if (!appointmentDao.updateSlot(connection, id, newStart, duration)) {
                throw ApiException.conflict("改约失败，预约状态已变化");
            }
            appointmentDao.decrementSlots(connection, appointment.storeId(), oldCovered);
            return null;
        });
        return view(id);
    }

    private AppointmentView view(long id) {
        return appointmentDao.findView(id)
                .orElseThrow(() -> ApiException.notFound("预约不存在"));
    }

    private void requireOwnerOrStaff(CurrentUser user, Appointment appointment) {
        if (user.role() == Role.CUSTOMER) {
            if (appointment.userId() != user.id()) {
                throw ApiException.forbidden("只能查看自己的预约");
            }
            return;
        }
        if (user.role() == Role.TECHNICIAN || STAFF_CAN_CANCEL.contains(user.role())) {
            return;
        }
        throw ApiException.forbidden("无权查看该预约");
    }

    private void requireAbleToChange(CurrentUser user, Appointment appointment) {
        if (user.role() == Role.CUSTOMER) {
            if (appointment.userId() != user.id()) {
                throw ApiException.forbidden("只能操作自己的预约");
            }
            return;
        }
        if (!STAFF_CAN_CANCEL.contains(user.role())) {
            throw ApiException.forbidden("无权操作该预约");
        }
    }

    /** 顾客必须在开始前 2 小时；前台/店长/管理员不受限。 */
    private void checkChangeWindow(CurrentUser user, Appointment appointment) {
        LocalDateTime now = LocalDateTime.now(Times.ZONE);
        if (!appointment.slotStart().isAfter(now)) {
            throw ApiException.conflict("预约时间已过");
        }
        if (user.role() == Role.CUSTOMER && now.isAfter(appointment.slotStart().minus(CANCEL_CUTOFF))) {
            throw ApiException.conflict("已过截止时间（预约开始前 2 小时），请联系门店");
        }
    }

    private LocalDateTime parseStart(String text) {
        LocalDateTime start;
        try {
            start = Times.parse(text);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
        if (start.getMinute() % SLOT_MINUTES != 0 || start.getSecond() != 0 || start.getNano() != 0) {
            throw ApiException.badRequest("预约时间必须落在整 30 分钟");
        }
        LocalDate date = start.toLocalDate();
        LocalDate today = LocalDate.now(Times.ZONE);
        if (date.isBefore(today) || !date.isBefore(today.plusDays(WINDOW_DAYS))) {
            throw ApiException.badRequest("日期超出可预约窗口（今天起 " + WINDOW_DAYS + " 天）");
        }
        return start;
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

    private String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.trim();
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }

    private boolean isDuplicateKey(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof SQLException sqlException && "23000".equals(sqlException.getSQLState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /** 服务时长覆盖的时段起点，30 分钟一格。 */
    private List<LocalDateTime> coveredSlots(LocalDateTime start, int durationMin) {
        List<LocalDateTime> slots = new ArrayList<>();
        int count = (int) Math.ceil(durationMin / (double) SLOT_MINUTES);
        for (int i = 0; i < count; i++) {
            slots.add(start.plusMinutes((long) i * SLOT_MINUTES));
        }
        return slots;
    }
}