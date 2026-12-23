package com.xiaomi.service;

import com.xiaomi.dao.ServiceTypeDao;
import com.xiaomi.dao.ServiceTypeDaoImpl;
import com.xiaomi.dao.SlaPolicyDao;
import com.xiaomi.dao.SlaPolicyDaoImpl;
import com.xiaomi.dao.WorkOrderDao;
import com.xiaomi.dao.WorkOrderDaoImpl;
import com.xiaomi.infra.Times;
import com.xiaomi.infra.Tx;
import com.xiaomi.model.ServiceType;
import com.xiaomi.model.SlaPolicy;
import com.xiaomi.model.SlaScanRow;
import com.xiaomi.sla.BusinessCalendar;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * SLA 计时与预警（BR-06、FR-S-01）：
 * 截止时间按营业时间（周一至周六 09:00–18:00）累加；扫描时剩余 ≤20% 预警、≤0 超时升级，
 * 每单每档只写一次事件（查 work_order_event 去重）。
 */
public class SlaServiceImpl implements SlaService {

    private static final double WARN_RATIO = 0.2;

    private final DataSource dataSource;
    private final WorkOrderDao workOrderDao;
    private final SlaPolicyDao slaPolicyDao;
    private final ServiceTypeDao serviceTypeDao;

    public SlaServiceImpl(DataSource dataSource) {
        this.dataSource = dataSource;
        this.workOrderDao = new WorkOrderDaoImpl(dataSource);
        this.slaPolicyDao = new SlaPolicyDaoImpl(dataSource);
        this.serviceTypeDao = new ServiceTypeDaoImpl(dataSource);
    }

    public LocalDateTime dueAt(Long serviceTypeId, String priority, LocalDateTime createdAt) {
        int hours = slaHours(serviceTypeId, priority);
        return hours <= 0 ? null : BusinessCalendar.slaDueAt(createdAt, hours);
    }

    public boolean pausesOnWaitingParts(Long serviceTypeId, String priority) {
        return policy(serviceTypeId, priority).map(SlaPolicy::pauseOnWaitingParts).orElse(true);
    }

    public int scan() {
        LocalDateTime now = LocalDateTime.now(Times.ZONE);
        int written = 0;
        for (SlaScanRow row : workOrderDao.listSlaScanRows()) {
            // 等待备件且策略为暂停：计时冻结，不预警，恢复时顺延截止时间
            if ("WAITING_PARTS".equals(row.status()) && row.pauseOnWaitingParts()) {
                continue;
            }
            long remaining = BusinessCalendar.businessMinutesBetween(now, row.slaDueAt());
            long total = row.slaHours() * 60L;
            if (!now.isBefore(row.slaDueAt())) {
                if (!workOrderDao.hasEvent(row.id(), "SLA_BREACH")) {
                    long overdue = BusinessCalendar.businessMinutesBetween(row.slaDueAt(), now);
                    writeEvent(row, "SLA_BREACH", "SLA 超时：已超 " + overdue + " 分钟，升级店长处理");
                    written++;
                }
            } else if (total > 0 && remaining <= total * WARN_RATIO) {
                if (!workOrderDao.hasEvent(row.id(), "SLA_WARN")) {
                    writeEvent(row, "SLA_WARN", "SLA 预警：剩余不足 20%（剩余 " + remaining + " 分钟）");
                    written++;
                }
            }
        }
        return written;
    }

    private void writeEvent(SlaScanRow row, String eventType, String note) {
        Tx.run(dataSource, connection -> workOrderDao.insertEvent(
                connection, row.id(), eventType, null, row.status(), null, note));
    }

    /** 策略小时数，没配策略回退 service_type.sla_hours。 */
    private int slaHours(Long serviceTypeId, String priority) {
        if (serviceTypeId == null) {
            return 0;
        }
        return policy(serviceTypeId, priority).map(SlaPolicy::hours)
                .orElseGet(() -> serviceTypeDao.findById(serviceTypeId).map(ServiceType::slaHours).orElse(0));
    }

    private Optional<SlaPolicy> policy(Long serviceTypeId, String priority) {
        if (serviceTypeId == null || priority == null) {
            return Optional.empty();
        }
        return slaPolicyDao.find(serviceTypeId, priority);
    }
}