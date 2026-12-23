package com.xiaomi.simulation;

/**
 * 一个策略跑完后的指标（规格 §11.3）。口径见 {@link SimulationEngine} 类注释。
 * 全部为合成仿真数据；数值保留一位/三位小数，便于逐字段比对可复现性。
 *
 * @param strategy        策略
 * @param appointments    生成的预约数（含爽约）
 * @param noShows         爽约数
 * @param orders          有效工单数（预约 − 爽约）
 * @param finished        完工数
 * @param unfinished      窗口结束时仍未完工（无安抚）的工单数
 * @param avgWaitMinutes  平均等待（分钟，营业分钟口径）
 * @param p95WaitMinutes  P95 等待（分钟）
 * @param slaMet          按时完工数
 * @param slaBreached     超时完工数
 * @param slaRate         SLA 达成率（%）
 * @param avgOvertimeMinutes 平均超时（仅超时单，分钟；无超时单为 null）
 * @param utilizationRate 技师利用率（%）
 * @param gini            负载 Gini（周统计取平均）
 * @param shortageCount   缺件工单数
 * @param shortageRate    缺件率（%）
 * @param firstTimeFixRate 一次修复率（%）
 * @param noShowRate      爽约率（%，外生常量）
 */
public record SimulationResult(
        Strategy strategy,
        int appointments,
        int noShows,
        int orders,
        int finished,
        int unfinished,
        double avgWaitMinutes,
        double p95WaitMinutes,
        int slaMet,
        int slaBreached,
        double slaRate,
        Double avgOvertimeMinutes,
        double utilizationRate,
        double gini,
        int shortageCount,
        double shortageRate,
        double firstTimeFixRate,
        double noShowRate,
        int abandoned,
        double abandonRate) {

    /** 兼容旧构造：abandoned / abandonRate 缺省为 0。 */
    public SimulationResult(Strategy strategy, int appointments, int noShows, int orders, int finished,
                            int unfinished, double avgWaitMinutes, double p95WaitMinutes, int slaMet,
                            int slaBreached, double slaRate, Double avgOvertimeMinutes, double utilizationRate,
                            double gini, int shortageCount, double shortageRate, double firstTimeFixRate,
                            double noShowRate) {
        this(strategy, appointments, noShows, orders, finished, unfinished, avgWaitMinutes, p95WaitMinutes,
                slaMet, slaBreached, slaRate, avgOvertimeMinutes, utilizationRate, gini, shortageCount,
                shortageRate, firstTimeFixRate, noShowRate, 0, 0.0);
    }

    public SimulationResult withAbandoned(int abandoned, double abandonRate) {
        return new SimulationResult(strategy, appointments, noShows, orders, finished, unfinished,
                avgWaitMinutes, p95WaitMinutes, slaMet, slaBreached, slaRate, avgOvertimeMinutes, utilizationRate,
                gini, shortageCount, shortageRate, firstTimeFixRate, noShowRate, abandoned, abandonRate);
    }

    /** CSV 表头。 */
    public static final String CSV_HEADER = "strategy,label,appointments,noShows,orders,finished,unfinished,abandoned,"
            + "avgWaitMinutes,p95WaitMinutes,slaMet,slaBreached,slaRate,avgOvertimeMinutes,"
            + "utilizationRate,gini,shortageCount,shortageRate,firstTimeFixRate,noShowRate";

    /** CSV 行。 */
    public String toCsvRow() {
        return String.join(",",
                strategy.name(),
                csv(strategy.label()),
                String.valueOf(appointments),
                String.valueOf(noShows),
                String.valueOf(orders),
                String.valueOf(finished),
                String.valueOf(unfinished),
                String.valueOf(abandoned),
                str(avgWaitMinutes),
                str(p95WaitMinutes),
                String.valueOf(slaMet),
                String.valueOf(slaBreached),
                str(slaRate),
                avgOvertimeMinutes == null ? "" : str(avgOvertimeMinutes),
                str(utilizationRate),
                str(gini),
                String.valueOf(shortageCount),
                str(shortageRate),
                str(firstTimeFixRate),
                str(noShowRate));
    }

    /** 一行 Markdown 表格。 */
    public String toMarkdownRow() {
        String ot = avgOvertimeMinutes == null ? "—" : fmt(avgOvertimeMinutes) + " 分";
        return "| " + strategy.label() + " | " + fmt(avgWaitMinutes) + " | " + fmt(p95WaitMinutes) + " | "
                + fmt(slaRate) + "% | " + ot + " | " + fmt(utilizationRate) + "% | " + fmt3(gini) + " | "
                + fmt(shortageRate) + "% | " + fmt(firstTimeFixRate) + "% | " + unfinished + " | " + abandoned + " | " + shortageCount + " |";
    }

    private static String csv(String text) {
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    private static String str(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "";
        }
        return String.valueOf(value);
    }

    private static String fmt(double value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }

    private static String fmt3(double value) {
        return String.format(java.util.Locale.ROOT, "%.3f", value);
    }
}
