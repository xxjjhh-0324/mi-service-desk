package com.xiaomi.simulation;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 仿真服务（规格 §7.2 `POST /api/v1/admin/simulation/run`、§11）。
 * 只产出指标与 CSV / Markdown 文本、不依赖 Servlet；文件落盘由 web 层做。
 */
public interface SimulationService {

    /** 管理员跑仿真：校验角色与参数，按策略逐个跑，返回对比结果。写文件的目录由实现决定（可为 null = 不写）。 */
    SimulationReport run(com.xiaomi.model.CurrentUser user, SimulationRequest request);

    /** 仿真请求体：策略名列表、天数、预约数、种子；为空的字段用规格默认值。 */
    record SimulationRequest(List<String> strategies, Integer days, Integer appointments, Long seed) {

        public SimulationReport run(SimulationService service, com.xiaomi.model.CurrentUser user) {
            return service.run(user, this);
        }
    }

    /** 一次仿真的产出：每个策略一行指标 + CSV / Markdown 文本 + 落盘路径（未写盘为 null）。 */
    record SimulationReport(
            int days,
            int appointments,
            long seed,
            String generatedAt,
            List<SimulationResult> results,
            String csv,
            String markdown,
            String csvPath,
            String markdownPath) {

        private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

        public static SimulationReport of(SimulationConfig config, LocalDateTime generatedAt,
                                          List<SimulationResult> results, String csvPath, String markdownPath) {
            return new SimulationReport(config.days(), config.appointments(), config.seed(),
                    generatedAt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                    List.copyOf(results), toCsv(results), toMarkdown(config, generatedAt, results),
                    csvPath, markdownPath);
        }

        /** CSV：表头 + 每个策略一行。 */
        public static String toCsv(List<SimulationResult> results) {
            StringBuilder sb = new StringBuilder();
            sb.append(SimulationResult.CSV_HEADER).append('\n');
            for (SimulationResult result : results) {
                sb.append(result.toCsvRow()).append('\n');
            }
            return sb.toString();
        }

        /** Markdown：元信息（模拟数据声明）+ 对比表 + 口径脚注。 */
        public static String toMarkdown(SimulationConfig config, LocalDateTime generatedAt,
                                        List<SimulationResult> results) {
            StringBuilder sb = new StringBuilder();
            sb.append("# 仿真对比结果（模拟数据）\n\n");
            sb.append("- 生成时间：").append(generatedAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))).append('\n');
            sb.append("- 配置：").append(config.days()).append(" 天 / ").append(config.appointments())
                    .append(" 预约 / 种子 ").append(config.seed()).append('\n');
            sb.append("- 说明：全部数据为合成仿真数据，非真实门店数据；同一随机种子重复运行结果一致。\n\n");
            sb.append("| 策略 | 平均等待(分) | P95 等待(分) | SLA 达成率 | 平均超时 | 利用率 | 负载 Gini | 缺件率 | 一次修复率 | 未完成 | 流失 | 缺件单数 |\n");
            sb.append("|---|---|---|---|---|---|---|---|---|---|---|---|\n");
            for (SimulationResult result : results) {
                sb.append(result.toMarkdownRow()).append('\n');
            }
            sb.append("\n口径：等待 = 建单 → 开始诊断的营业分钟；SLA 达成率 = 完工 ≤ 截止 的比例；平均超时仅统计超时单；")
                    .append("利用率 = 技师占用营业分钟 ÷（技师数 × 总营业分钟）；Gini = 按自然周统计每人派单数的基尼系数取平均；")
                    .append("缺件率 = 发生过缺件的工单 ÷ 有效工单；一次修复率 = 1 − 返修 ÷ 完工；流失 = 排队超过 240 营业分钟仍未开始诊断的工单数；")
                    .append("未完成 = 窗口结束时未完工且未流失的工单数；爽约率为配置常量（外生）。全部为合成仿真数据。\n");
            return sb.toString();
        }
    }
}
