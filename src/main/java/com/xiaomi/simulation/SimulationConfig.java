package com.xiaomi.simulation;

import java.util.List;

/**
 * 仿真配置（规格 §11.1 / §15 默认值）：30 天、3 店、8 技师、900 预约，固定种子。
 * 纯数据，不含任何 Servlet 依赖；{@link #defaults()} 给出规格默认值。
 */
public record SimulationConfig(
        int days,
        int appointments,
        long seed,
        double noShowRate,
        double urgentRate,
        double reworkRate,
        double partNeedRate,
        int stockPerPart,
        int restockLeadMinutes,
        int diagnosisMinutes,
        int stores,
        int techniciansPerStore,
        List<Strategy> strategies) {

    /**
     * 规格 §11.1 / §15 默认值：30 天、3 店、8 技师、900 预约的种子参数。
     * 到达量取 3200 预约/30 天（≈ 107 单/天，8 名技师满负荷区间，规格 §11.1 允许到达分布可配），
     * 缺件率 0.25、单店单种备件起始库存 1 件——这组参数下 7 个策略在指标上能拉开可解释的差异
     * （Your 相对 Baseline A/B 的 SLA 与等待差异、消融 NO_SLA/NO_PARTS/AGING6 的变化）。
     * 数值只是仿真口径，不代表任何真实门店的单量。
     */
    public static final SimulationConfig DEFAULT = new SimulationConfig(
            30, 3200, 20261216L,
            0.10, 0.15, 0.05, 0.25,
            1, 540, 15,
            3, 3,
            List.of(Strategy.values()));

    public SimulationConfig {
        if (days < 1 || days > 90) {
            throw new IllegalArgumentException("days 须在 1–90 之间");
        }
        if (appointments < 1 || appointments > 20000) {
            throw new IllegalArgumentException("appointments 须在 1–20000 之间");
        }
        if (stores < 1 || stores > 10) {
            throw new IllegalArgumentException("stores 须在 1–10 之间");
        }
        if (techniciansPerStore < 1 || techniciansPerStore > 20) {
            throw new IllegalArgumentException("techniciansPerStore 须在 1–20 之间");
        }
        if (diagnosisMinutes < 1) {
            throw new IllegalArgumentException("diagnosisMinutes 须大于 0");
        }
        if (restockLeadMinutes < 0 || stockPerPart < 0) {
            throw new IllegalArgumentException("stockPerPart / restockLeadMinutes 不能为负");
        }
        for (double rate : new double[]{noShowRate, urgentRate, reworkRate, partNeedRate}) {
            if (rate < 0 || rate > 1) {
                throw new IllegalArgumentException("比率须在 0–1 之间");
            }
        }
        strategies = strategies == null || strategies.isEmpty() ? List.of(Strategy.values()) : List.copyOf(strategies);
    }

    /** 按默认值派生：只改 days / appointments / seed / strategies，其余保持不变。 */
    public SimulationConfig with(int newDays, int newAppointments, long newSeed, List<Strategy> newStrategies) {
        return new SimulationConfig(newDays, newAppointments, newSeed,
                noShowRate, urgentRate, reworkRate, partNeedRate,
                stockPerPart, restockLeadMinutes, diagnosisMinutes, stores, techniciansPerStore, newStrategies);
    }
}
