package com.xiaomi.service;

import com.xiaomi.dispatch.DispatchScorer;
import com.xiaomi.dispatch.QueueRanker;
import com.xiaomi.dao.ServiceTypeDao;
import com.xiaomi.dao.ServiceTypeDaoImpl;
import com.xiaomi.dao.SettingsDao;
import com.xiaomi.dao.SettingsDaoImpl;
import com.xiaomi.dao.TechnicianDao;
import com.xiaomi.dao.TechnicianDaoImpl;
import com.xiaomi.dao.WorkOrderDao;
import com.xiaomi.dao.WorkOrderDaoImpl;
import com.xiaomi.infra.Times;
import com.xiaomi.infra.Tx;
import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.DispatchSuggestion;
import com.xiaomi.model.DispatchWeights;
import com.xiaomi.model.QueueOrder;
import com.xiaomi.model.Role;
import com.xiaomi.model.ServiceType;
import com.xiaomi.model.Technician;
import com.xiaomi.model.TechnicianCandidate;
import com.xiaomi.model.WorkOrder;
import com.xiaomi.model.WorkOrderStatus;
import com.xiaomi.model.WorkOrderView;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 派单（需求规格 BR-04/BR-05、FR-M-02/03）：
 * suggest 给评分建议（不改数据），assign 执行自动/手动派单并写 ASSIGN 事件。
 * 评分与排队算法在 com.xiaomi.dispatch 纯函数里，本类只做权限、状态、事务。
 */
public class DispatchServiceImpl implements DispatchService {

    private static final Set<Role> DISPATCH_ROLES = Set.of(Role.MANAGER, Role.ADMIN);
    private static final Set<WorkOrderStatus> DISPATCHABLE = Set.of(WorkOrderStatus.CREATED, WorkOrderStatus.ASSIGNED);
    /** 进行中状态，用于「同一技师重复派单」判定。 */
    private static final int CANDIDATE_LIMIT = 3;
    private static final int NOTE_MAX_LENGTH = 500;

    private final DataSource dataSource;
    private final WorkOrderDao workOrderDao;
    private final TechnicianDao technicianDao;
    private final ServiceTypeDao serviceTypeDao;
    private final SettingsDao settingsDao;

    public DispatchServiceImpl(DataSource dataSource) {
        this.dataSource = dataSource;
        this.workOrderDao = new WorkOrderDaoImpl(dataSource);
        this.technicianDao = new TechnicianDaoImpl(dataSource);
        this.serviceTypeDao = new ServiceTypeDaoImpl(dataSource);
        this.settingsDao = new SettingsDaoImpl(dataSource);
    }

    public DispatchSuggestion suggest(CurrentUser user, long orderId) {
        requireDispatcher(user);
        WorkOrder order = workOrderDao.findById(orderId)
                .orElseThrow(() -> ApiException.notFound("工单不存在"));
        requireDispatchable(order);
        WorkOrderView view = workOrderDao.findView(orderId).orElseThrow();

        DispatchWeights weights = readWeights();
        int agingCap = readAgingCap();
        LocalDateTime now = LocalDateTime.now(Times.ZONE);

        List<TechnicianCandidate> all = candidatesOf(order);
        List<DispatchScorer.Scored> ranked = DispatchScorer.rank(all, context(order, now), weights);
        List<DispatchSuggestion.CandidateView> candidateViews = new ArrayList<>();
        for (DispatchScorer.Scored scored : ranked.stream().limit(CANDIDATE_LIMIT).toList()) {
            candidateViews.add(new DispatchSuggestion.CandidateView(
                    scored.candidate().technicianId(),
                    scored.candidate().displayName(),
                    scored.score(),
                    scored.factors(),
                    scored.reasons()));
        }
        DispatchSuggestion.CandidateView suggested = candidateViews.isEmpty() ? null : candidateViews.get(0);
        String message = suggested == null
                ? "暂无可用技师，工单进入队列排队"
                : "建议派给 " + suggested.displayName() + "（评分 " + suggested.score() + "），可在下方手动改派";

        List<DispatchSuggestion.QueueEntry> queue = queueEntries(order.storeId(), now, agingCap, orderId);
        return new DispatchSuggestion(orderId, view.orderNo(), order.status().name(),
                order.serviceTypeId(), view.serviceName(), order.priority(),
                weights, suggested, candidateViews, queue, message);
    }

    public WorkOrderView assign(CurrentUser user, long orderId, Long technicianId, String reason) {
        requireDispatcher(user);
        WorkOrder order = workOrderDao.findById(orderId)
                .orElseThrow(() -> ApiException.notFound("工单不存在"));
        requireDispatchable(order);

        boolean reassign = order.technicianId() != null;
        LocalDateTime now = LocalDateTime.now(Times.ZONE);
        String note;

        if (technicianId == null) {
            // 自动派单：取评分第一
            List<TechnicianCandidate> all = candidatesOf(order);
            List<DispatchScorer.Scored> ranked = DispatchScorer.rank(all, context(order, now), readWeights());
            if (ranked.isEmpty()) {
                throw ApiException.conflict("暂无可用技师，工单进入队列排队");
            }
            DispatchScorer.Scored top = ranked.get(0);
            technicianId = top.candidate().technicianId();
            note = (reassign ? "改派（自动）：" : "自动派单：") + "评分 " + top.score()
                    + "；" + String.join("；", top.reasons());
        } else {
            // 手动派单：必须填原因
            String trimmedReason = reason == null ? null : reason.trim();
            if (trimmedReason == null || trimmedReason.isEmpty()) {
                throw ApiException.badRequest("手动派单需要填写原因");
            }
            Technician technician = technicianDao.findById(technicianId)
                    .orElseThrow(() -> ApiException.notFound("技师不存在"));
            if (technician.storeId() != order.storeId() || !technician.active()) {
                throw ApiException.badRequest("所选技师不在本门店或未启用");
            }
            if (reassign && order.technicianId() == technicianId) {
                throw ApiException.conflict("工单已派给这位技师");
            }
            note = (reassign ? "改派（手动）：" : "手动派单：") + trimmedReason;
        }
        if (note.length() > NOTE_MAX_LENGTH) {
            note = note.substring(0, NOTE_MAX_LENGTH);
        }

        long techId = technicianId;
        WorkOrderStatus from = order.status();
        WorkOrderStatus to = WorkOrderStatus.ASSIGNED;
        String eventNote = note;
        Boolean ok = Tx.run(dataSource, connection -> {
            if (!workOrderDao.assign(connection, orderId, techId, from, to)) {
                throw ApiException.conflict("派单失败，工单状态已变化");
            }
            workOrderDao.insertEvent(connection, orderId, "ASSIGN", from.name(), to.name(), user.id(), eventNote);
            technicianDao.touchLastAssigned(connection, techId, LocalDateTime.now(Times.ZONE));
            return true;
        });
        if (ok == null || !ok) {
            throw ApiException.conflict("派单失败");
        }
        return workOrderDao.findView(orderId).orElseThrow();
    }

    /** 候选技师（硬过滤：进行中工单未满 max_load）。 */
    private List<TechnicianCandidate> candidatesOf(WorkOrder order) {
        if (order.serviceTypeId() == null) {
            return List.of();
        }
        List<TechnicianCandidate> all = technicianDao.findCandidates(order.storeId(), order.serviceTypeId());
        List<TechnicianCandidate> filtered = new ArrayList<>();
        for (TechnicianCandidate candidate : all) {
            if (candidate.activeLoad() < candidate.maxLoad()) {
                filtered.add(candidate);
            }
        }
        return filtered;
    }

    private DispatchScorer.Context context(WorkOrder order, LocalDateTime now) {
        int slaHours = 0;
        String serviceName = "";
        if (order.serviceTypeId() != null) {
            ServiceType serviceType = serviceTypeDao.findById(order.serviceTypeId()).orElse(null);
            if (serviceType != null) {
                slaHours = serviceType.slaHours();
                serviceName = serviceType.name();
            }
        }
        return new DispatchScorer.Context(now, order.priority(), order.slaDueAt(), slaHours, serviceName);
    }

    private List<DispatchSuggestion.QueueEntry> queueEntries(long storeId, LocalDateTime now, int agingCap,
                                                            long currentOrderId) {
        List<QueueOrder> orders = workOrderDao.listQueue(storeId);
        List<DispatchSuggestion.QueueEntry> entries = new ArrayList<>();
        for (QueueRanker.Entry entry : QueueRanker.rank(orders, now, agingCap)) {
            QueueOrder order = entry.order();
            entries.add(new DispatchSuggestion.QueueEntry(
                    order.id(), order.orderNo(), order.priority(), entry.score(), entry.waitingMinutes(),
                    entry.position(),
                    order.promisedAt() == null ? null : Times.iso(order.promisedAt()),
                    Times.iso(order.createdAt())));
        }
        return entries;
    }

    private void requireDispatcher(CurrentUser user) {
        if (!DISPATCH_ROLES.contains(user.role())) {
            throw ApiException.forbidden("只有店长或管理员可以派单");
        }
    }

    private void requireDispatchable(WorkOrder order) {
        if (!DISPATCHABLE.contains(order.status())) {
            throw ApiException.conflict("当前状态不可派单：" + order.status());
        }
    }

    /** 权重从 settings 读（dispatch.weight.*），解析失败回退默认。 */
    private DispatchWeights readWeights() {
        Map<String, String> settings = settingsDao.findAll();
        return new DispatchWeights(
                readDouble(settings, "dispatch.weight.skill", DispatchWeights.DEFAULT.skill()),
                readDouble(settings, "dispatch.weight.load", DispatchWeights.DEFAULT.load()),
                readDouble(settings, "dispatch.weight.fairness", DispatchWeights.DEFAULT.fairness()),
                readDouble(settings, "dispatch.weight.sla", DispatchWeights.DEFAULT.sla()),
                readDouble(settings, "dispatch.weight.parts", DispatchWeights.DEFAULT.parts()));
    }

    private int readAgingCap() {
        Map<String, String> settings = settingsDao.findAll();
        try {
            return Integer.parseInt(settings.getOrDefault("queue.aging.cap",
                    String.valueOf(QueueRanker.DEFAULT_AGING_CAP)).trim());
        } catch (NumberFormatException e) {
            return QueueRanker.DEFAULT_AGING_CAP;
        }
    }

    private double readDouble(Map<String, String> settings, String key, double fallback) {
        try {
            return Double.parseDouble(settings.getOrDefault(key, String.valueOf(fallback)).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}