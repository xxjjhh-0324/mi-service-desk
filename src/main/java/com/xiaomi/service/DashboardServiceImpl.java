package com.xiaomi.service;

import com.xiaomi.dao.DashboardDao;
import com.xiaomi.dao.DashboardDaoImpl;
import com.xiaomi.infra.Times;
import com.xiaomi.model.CurrentUser;
import com.xiaomi.model.DashboardOrderRow;
import com.xiaomi.model.DashboardSummary;
import com.xiaomi.model.Role;
import com.xiaomi.model.Technician;

import javax.sql.DataSource;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 指标看板（FR-M-06 / 8.3）：等待、SLA、利用率、缺件率、Gini。
 * 口径见 {@link DashboardSummary}；本类只做聚合，不改库。
 */
public class DashboardServiceImpl implements DashboardService {

    /** 营业时间 09:00–18:00（BR-06），用于技师利用率的分母与占用时长裁剪。 */
    private static final int OPEN_HOUR = 9;
    private static final int CLOSE_HOUR = 18;
    private static final int BUSINESS_MINUTES = (CLOSE_HOUR - OPEN_HOUR) * 60;

    private final DashboardDao dashboardDao;

    public DashboardServiceImpl(DataSource dataSource) {
        this.dashboardDao = new DashboardDaoImpl(dataSource);
    }

    public DashboardSummary summary(CurrentUser user, LocalDate date) {
        if (user == null || (user.role() != Role.MANAGER && user.role() != Role.ADMIN)) {
            throw ApiException.forbidden("只有店长或管理员可以查看指标看板");
        }
        LocalDate day = date == null ? LocalDate.now(Times.ZONE) : date;
        LocalDateTime now = LocalDateTime.now(Times.ZONE);
        List<DashboardOrderRow> orders = dashboardDao.findOrdersCreatedBetween(day.atStartOfDay(),
                day.plusDays(1).atStartOfDay());
        List<Technician> technicians = dashboardDao.findActiveTechnicians();
        int shortage = shortageCount(orders);

        return new DashboardSummary(
                day.toString(),
                orders.size(),
                waitingOf(orders),
                slaOf(orders, now),
                utilizationOf(orders, technicians, day, now),
                shortage,
                rate(shortage, orders.size()),
                giniOf(day, technicians));
    }

    private DashboardSummary.Waiting waitingOf(List<DashboardOrderRow> orders) {
        List<Long> waits = new ArrayList<>();
        for (DashboardOrderRow order : orders) {
            if (order.startedAt() != null) {
                waits.add(Math.max(0, Duration.between(order.createdAt(), order.startedAt()).toMinutes()));
            }
        }
        Collections.sort(waits);
        if (waits.isEmpty()) {
            return new DashboardSummary.Waiting(0, null, null);
        }
        double sum = 0;
        for (long minutes : waits) {
            sum += minutes;
        }
        int index = (int) Math.ceil(waits.size() * 0.95) - 1;
        return new DashboardSummary.Waiting(waits.size(), round1(sum / waits.size()),
                (double) waits.get(Math.max(0, Math.min(index, waits.size() - 1))));
    }

    private DashboardSummary.Sla slaOf(List<DashboardOrderRow> orders, LocalDateTime now) {
        int met = 0;
        int breached = 0;
        int pending = 0;
        long overtimeMinutes = 0;
        for (DashboardOrderRow order : orders) {
            if (order.slaDueAt() == null || "CANCELLED".equals(order.status())) {
                continue;
            }
            if (order.finishedAt() != null) {
                if (!order.finishedAt().isAfter(order.slaDueAt())) {
                    met++;
                } else {
                    breached++;
                    overtimeMinutes += Duration.between(order.slaDueAt(), order.finishedAt()).toMinutes();
                }
            } else if (now.isAfter(order.slaDueAt())) {
                breached++;
                overtimeMinutes += Duration.between(order.slaDueAt(), now).toMinutes();
            } else {
                pending++;
            }
        }
        Double avgOvertime = breached == 0 ? null : round1((double) overtimeMinutes / breached);
        return new DashboardSummary.Sla(met, breached, pending, rate(met, met + breached), avgOvertime);
    }

    private DashboardSummary.Utilization utilizationOf(List<DashboardOrderRow> orders, List<Technician> technicians,
                                                      LocalDate day, LocalDateTime now) {
        Map<Long, Integer> orderCounts = new HashMap<>();
        Map<Long, Integer> busyMinutes = new HashMap<>();
        for (DashboardOrderRow order : orders) {
            if (order.technicianId() == null) {
                continue;
            }
            orderCounts.merge(order.technicianId(), 1, Integer::sum);
            int busy = busyMinutesWithin(order, day, now);
            if (busy > 0) {
                busyMinutes.merge(order.technicianId(), busy, Integer::sum);
            }
        }
        List<DashboardSummary.TechLoad> loads = new ArrayList<>();
        int totalBusy = 0;
        for (Technician technician : technicians) {
            int busy = busyMinutes.getOrDefault(technician.id(), 0);
            totalBusy += busy;
            loads.add(new DashboardSummary.TechLoad(technician.id(), technician.displayName(),
                    orderCounts.getOrDefault(technician.id(), 0), busy));
        }
        int capacity = technicians.size() * BUSINESS_MINUTES;
        return new DashboardSummary.Utilization(technicians.size(), totalBusy, capacity,
                rate(totalBusy, capacity), loads);
    }

    /** 工单在当日营业时段内占用的分钟数：未开始记 0，进行中算到当前时间。 */
    private int busyMinutesWithin(DashboardOrderRow order, LocalDate day, LocalDateTime now) {
        if (order.startedAt() == null) {
            return 0;
        }
        LocalDateTime open = day.atTime(OPEN_HOUR, 0);
        LocalDateTime close = day.atTime(CLOSE_HOUR, 0);
        LocalDateTime from = order.startedAt().isBefore(open) ? open : order.startedAt();
        LocalDateTime to = order.finishedAt() != null ? order.finishedAt() : now;
        if (to.isAfter(close)) {
            to = close;
        }
        if (!to.isAfter(from)) {
            return 0;
        }
        return (int) Duration.between(from, to).toMinutes();
    }

    private int shortageCount(List<DashboardOrderRow> orders) {
        int count = 0;
        for (DashboardOrderRow order : orders) {
            if (order.shortage()) {
                count++;
            }
        }
        return count;
    }

    private DashboardSummary.Gini giniOf(LocalDate day, List<Technician> technicians) {
        LocalDate weekStart = day.minusDays(day.getDayOfWeek().getValue() - DayOfWeek.MONDAY.getValue());
        LocalDate weekEnd = weekStart.plusDays(6);
        Map<Long, Integer> weekCounts = dashboardDao.countOrdersByTechnician(weekStart.atStartOfDay(),
                weekEnd.plusDays(1).atStartOfDay());
        List<DashboardSummary.TechLoad> loads = new ArrayList<>();
        List<Integer> values = new ArrayList<>();
        for (Technician technician : technicians) {
            int count = weekCounts.getOrDefault(technician.id(), 0);
            values.add(count);
            loads.add(new DashboardSummary.TechLoad(technician.id(), technician.displayName(), count, 0));
        }
        return new DashboardSummary.Gini(weekStart.toString(), weekEnd.toString(), gini(values), loads);
    }

    /** 基尼系数：G = Σ(2i − n − 1)·xᵢ / (n·Σx)，x 升序；全为 0 时记 0。 */
    private static double gini(List<Integer> values) {
        int n = values.size();
        if (n == 0) {
            return 0;
        }
        long sum = 0;
        for (int value : values) {
            sum += value;
        }
        if (sum == 0) {
            return 0;
        }
        List<Integer> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        double weighted = 0;
        for (int i = 0; i < n; i++) {
            weighted += (2.0 * (i + 1) - n - 1) * sorted.get(i);
        }
        return Math.round(weighted / (n * (double) sum) * 1000.0) / 1000.0;
    }

    private static Double rate(long part, long total) {
        return total == 0 ? null : round1(part * 100.0 / total);
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
