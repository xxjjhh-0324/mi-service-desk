package com.xiaomi.dispatch;

import com.xiaomi.model.DispatchFactors;
import com.xiaomi.model.DispatchWeights;
import com.xiaomi.model.TechnicianCandidate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 派单评分（需求规格 BR-04）：纯函数，不碰数据库和 Servlet。
 * 五个因子各自归一到 0–1 后加权求和：技能 0.35、负载 0.25、公平 0.15、SLA 0.15、备件 0.10。
 * 同分按技师工号升序，保证同输入结果确定；只有第一名带 Top3 理由（其余候选也给出因子的 Top3 理由，便于比较）。
 */
public final class DispatchScorer {

    /** 技能等级上限（technician_skill.level 演示数据为 1–3）。 */
    public static final int MAX_SKILL_LEVEL = 3;
    /** 历史完成数达到该值记满分。 */
    public static final int COMPLETED_SATURATION = 5;

    private DispatchScorer() {
    }

    /** 一次评分的上下文：同一张工单对所有候选都相同。 */
    public record Context(LocalDateTime now, String priority, LocalDateTime slaDueAt,
                          int slaHours, String serviceName) {
    }

    /** 一名候选的评分结果。 */
    public record Scored(TechnicianCandidate candidate, double score, DispatchFactors factors,
                         List<String> reasons) {
    }

    /** 按总分降序排名，同分按技师工号升序。 */
    public static List<Scored> rank(List<TechnicianCandidate> candidates, Context context, DispatchWeights weights) {
        List<Scored> scored = new ArrayList<>();
        for (TechnicianCandidate candidate : candidates) {
            scored.add(score(candidate, context, weights));
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed()
                .thenComparingLong(item -> item.candidate().technicianId()));
        return scored;
    }

    public static Scored score(TechnicianCandidate candidate, Context context, DispatchWeights weights) {
        double skill = skillScore(candidate);
        double load = loadScore(candidate);
        double fairness = fairnessScore(candidate, context.now());
        double sla = slaScore(context);
        double parts = 1.0;
        double total = weights.skill() * skill
                + weights.load() * load
                + weights.fairness() * fairness
                + weights.sla() * sla
                + weights.parts() * parts;
        DispatchFactors factors = new DispatchFactors(
                round(skill), round(load), round(fairness), round(sla), round(parts));
        return new Scored(candidate, round(total), factors,
                reasons(candidate, context, weights, skill, load, fairness, sla, parts));
    }

    /** 技能匹配 = 0.6 × (等级/3) + 0.4 × min(1, 该服务历史完成数/5)。 */
    private static double skillScore(TechnicianCandidate candidate) {
        double level = clamp(candidate.skillLevel() / (double) MAX_SKILL_LEVEL);
        double history = Math.min(1.0, candidate.completedCount() / (double) COMPLETED_SATURATION);
        return 0.6 * level + 0.4 * history;
    }

    /** 当前负载 = 1 − 进行中工单数 / max_load。 */
    private static double loadScore(TechnicianCandidate candidate) {
        if (candidate.maxLoad() <= 0) {
            return 0.0;
        }
        return clamp(1.0 - candidate.activeLoad() / (double) candidate.maxLoad());
    }

    /** 公平性：距上次派单越久越高，24 小时记满；从未派过单记 1。 */
    private static double fairnessScore(TechnicianCandidate candidate, LocalDateTime now) {
        if (candidate.lastAssignedAt() == null) {
            return 1.0;
        }
        long minutes = Duration.between(candidate.lastAssignedAt(), now).toMinutes();
        if (minutes <= 0) {
            return 0.0;
        }
        return clamp(minutes / (24.0 * 60.0));
    }

    /**
     * SLA 紧急度：有 sla_due_at 时按「已过时间 / SLA 时长」归一（剩余越少越高）；
     * M4 工单还没有 sla_due_at（M5 计算），按优先级给底分：NORMAL 0.4、URGENT 0.7、REWORK 1.0。
     * 该因子只与工单有关，对同一张工单的所有候选相同，不影响候选间排序。
     */
    private static double slaScore(Context context) {
        if (context.slaDueAt() != null && context.slaHours() > 0) {
            long remaining = Duration.between(context.now(), context.slaDueAt()).toMinutes();
            return clamp(1.0 - remaining / (context.slaHours() * 60.0));
        }
        return switch (context.priority() == null ? "" : context.priority()) {
            case "REWORK" -> 1.0;
            case "URGENT" -> 0.7;
            default -> 0.4;
        };
    }

    /** 按「权重 × 因子分」的贡献从高到低取 3 条理由。 */
    private static List<String> reasons(TechnicianCandidate candidate, Context context, DispatchWeights weights,
                                        double skill, double load, double fairness, double sla, double parts) {
        List<Reason> items = new ArrayList<>();
        items.add(new Reason(weights.skill() * skill,
                "技能匹配：" + context.serviceName() + " " + candidate.skillLevel() + " 级，历史完成 " + candidate.completedCount() + " 单"));
        items.add(new Reason(weights.load() * load,
                "当前负载：进行中 " + candidate.activeLoad() + "/" + candidate.maxLoad() + " 单"));
        items.add(new Reason(weights.fairness() * fairness, fairnessReason(candidate, context.now())));
        items.add(new Reason(weights.sla() * sla, slaReason(context)));
        items.add(new Reason(weights.parts() * parts, "备件就绪：暂无必需备件信息"));
        items.sort(Comparator.comparingDouble(Reason::contribution).reversed());
        return items.stream().limit(3).map(Reason::text).toList();
    }

    private static String fairnessReason(TechnicianCandidate candidate, LocalDateTime now) {
        if (candidate.lastAssignedAt() == null) {
            return "公平性：尚未派过单";
        }
        long hours = Math.max(0, Duration.between(candidate.lastAssignedAt(), now).toMinutes() / 60);
        return "公平性：距上次派单 " + hours + " 小时";
    }

    private static String slaReason(Context context) {
        if (context.slaDueAt() != null) {
            long remaining = Duration.between(context.now(), context.slaDueAt()).toMinutes();
            return "SLA 紧急度：距截止还剩 " + remaining + " 分钟";
        }
        return "SLA 紧急度：优先级 " + context.priority();
    }

    private static double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static double round(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }

    private record Reason(double contribution, String text) {
    }
}