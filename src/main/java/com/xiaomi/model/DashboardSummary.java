package com.xiaomi.model;

import java.util.List;

/**
 * 指标看板汇总（FR-M-06 / 8.3），数值全部由数据库按下列口径算出：
 *
 * <ul>
 *   <li>当日工单：created_at 落在 [date 00:00, 次日 00:00)（Asia/Shanghai）。</li>
 *   <li>等待：started_at - created_at（分钟），只统计已开始处理的工单；avg 与 P95。</li>
 *   <li>SLA：sla_due_at 非空且未取消的工单里，met = 按时完成，breached = 已超时（含未完成但已过截止），
 *       pending = 未到期；rate = met /（met + breached），无分母时为 null。</li>
 *   <li>利用率：各在岗技师当日营业时段（09:00–18:00）内的工单占用时长 /（在岗技师数 × 540 分钟）。</li>
 *   <li>缺件率：当日工单中出现过 WAITING_PARTS 的比例。</li>
 *   <li>Gini：date 所在自然周（周一至周日）各在岗技师承接工单数的基尼系数（BR-12）。</li>
 * </ul>
 *
 * <p>所有 rate 字段都是百分比（0–100，保留一位小数），无分母时为 null。</p>
 */
public record DashboardSummary(
        String date,
        int orderCount,
        Waiting waiting,
        Sla sla,
        Utilization utilization,
        int shortageCount,
        Double shortageRate,
        Gini gini
) {

    /** 等待时长：sampleCount 为样本数，无样本时 avg/p95 为 null。 */
    public record Waiting(int sampleCount, Double avgMinutes, Double p95Minutes) {
    }

    public record Sla(int met, int breached, int pending, Double rate, Double avgOvertimeMinutes) {
    }

    public record Utilization(int activeTechnicians, int busyMinutes, int capacityMinutes, Double rate,
                              List<TechLoad> technicians) {
    }

    /** 单个技师的负载：orderCount 为统计窗口内承接的工单数，busyMinutes 为占用时长。 */
    public record TechLoad(long technicianId, String displayName, int orderCount, int busyMinutes) {
    }

    public record Gini(String weekStart, String weekEnd, double value, List<TechLoad> loads) {
    }
}
