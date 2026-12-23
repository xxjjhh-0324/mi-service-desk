package com.xiaomi.simulation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 仿真引擎（规格 §11）的单元测试：可复现性、策略方向、配置参数。
 * 不依赖数据库和 Servlet。
 */
class SimulationEngineTest {

    @Test
    void sameSeedGivesIdenticalMetrics() {
        SimulationConfig config = SimulationConfig.DEFAULT;
        SimulationResult first = SimulationEngine.run(config, Strategy.YOURS);
        SimulationResult second = SimulationEngine.run(config, Strategy.YOURS);
        assertEquals(first, second, "同一配置同一策略两次运行结果必须完全一致");
    }

    @Test
    void differentSeedsGiveDifferentMetrics() {
        SimulationConfig base = SimulationConfig.DEFAULT;
        SimulationResult a = SimulationEngine.run(
                base.with(base.days(), base.appointments(), 1L, List.of(Strategy.YOURS)), Strategy.YOURS);
        SimulationResult b = SimulationEngine.run(
                base.with(base.days(), base.appointments(), 2L, List.of(Strategy.YOURS)), Strategy.YOURS);
        assertNotNull(a);
        assertNotNull(b);
        assertTrue(a.avgWaitMinutes() != b.avgWaitMinutes() || a.slaRate() != b.slaRate(),
                "不同种子应得到不同指标");
    }

    @Test
    void allDefaultsRunWithinSimulationWindow() {
        for (Strategy strategy : Strategy.values()) {
            SimulationResult result = SimulationEngine.run(SimulationConfig.DEFAULT, strategy);
            assertEquals(SimulationConfig.DEFAULT.appointments(), result.appointments(), strategy + " 预约数");
            assertEquals(result.appointments(), result.orders() + result.noShows(), strategy + " 有效工单 + 爽约 = 预约");
            assertEquals(result.orders(), result.finished() + result.unfinished(), strategy + " 完工 + 未完成 = 有效工单");
            assertTrue(result.slaRate() >= 0 && result.slaRate() <= 100, strategy + " SLA 达成率范围");
            assertTrue(result.utilizationRate() >= 0 && result.utilizationRate() <= 100, strategy + " 利用率范围");
            assertTrue(result.gini() >= 0, strategy + " Gini 非负");
        }
    }

    @Test
    void yoursBeatsBaselinesOnSlaUnderDefaults() {
        SimulationConfig config = SimulationConfig.DEFAULT;
        SimulationResult baselineA = SimulationEngine.run(config, Strategy.BASELINE_A);
        SimulationResult baselineB = SimulationEngine.run(config, Strategy.BASELINE_B);
        SimulationResult yours = SimulationEngine.run(config, Strategy.YOURS);
        assertTrue(yours.slaRate() > baselineA.slaRate(),
                "Your 的 SLA 达成率应高于 Baseline A（" + yours.slaRate() + " vs " + baselineA.slaRate() + "）");
        assertTrue(yours.slaRate() > baselineB.slaRate(),
                "Your 的 SLA 达成率应高于 Baseline B（" + yours.slaRate() + " vs " + baselineB.slaRate() + "）");
        assertTrue(yours.avgWaitMinutes() < baselineA.avgWaitMinutes(),
                "Your 的平均等待应低于 Baseline A（" + yours.avgWaitMinutes() + " vs " + baselineA.avgWaitMinutes() + "）");
        assertTrue(yours.avgWaitMinutes() < baselineB.avgWaitMinutes(),
                "Your 的平均等待应低于 Baseline B（" + yours.avgWaitMinutes() + " vs " + baselineB.avgWaitMinutes() + "）");
    }

    @Test
    void ablationPartsChangesShortageOutcome() {
        SimulationConfig config = SimulationConfig.DEFAULT;
        SimulationResult full = SimulationEngine.run(config, Strategy.YOURS);
        SimulationResult noParts = SimulationEngine.run(config, Strategy.YOURS_NO_PARTS);
        // 去掉备件预检后：缺件单不再派单前跳过，技师诊断后才发现缺件并占位阻塞，缺件单与 SLA 均变差
        assertTrue(full.shortageCount() < noParts.shortageCount(),
                "有备件预检应减少缺件单（" + full.shortageCount() + " vs " + noParts.shortageCount() + "）");
        assertTrue(full.slaRate() > noParts.slaRate(),
                "有备件预检应提高 SLA 达成率（" + full.slaRate() + " vs " + noParts.slaRate() + "）");
    }

    @Test
    void csvAndMarkdownContainEveryStrategyRow() {
        SimulationConfig config = SimulationConfig.DEFAULT.with(30, 900, 20261216L, List.of(Strategy.values()));
        List<SimulationResult> results = List.of(
                SimulationEngine.run(config, Strategy.BASELINE_A),
                SimulationEngine.run(config, Strategy.BASELINE_B),
                SimulationEngine.run(config, Strategy.YOURS));
        String csv = SimulationService.SimulationReport.toCsv(results);
        String md = SimulationService.SimulationReport.toMarkdown(config, java.time.LocalDateTime.of(2026, 12, 16, 18, 0), results);
        for (Strategy strategy : List.of(Strategy.BASELINE_A, Strategy.BASELINE_B, Strategy.YOURS)) {
            assertTrue(csv.contains(strategy.name()), "CSV 应包含 " + strategy.name());
            assertTrue(md.contains(strategy.label()), "Markdown 应包含 " + strategy.label());
        }
        assertTrue(md.contains("模拟数据"), "Markdown 应声明模拟数据");
        assertEquals(4, csv.split("\n").length, "CSV 应有表头 + 3 行");
        assertEquals(20, csv.split("\n")[0].split(",", -1).length, "CSV 表头应为 20 列");
        assertEquals(20, csv.split("\n")[1].split(",", -1).length, "CSV 数据行应为 20 列");
        // Markdown 表格：表头 12 列、分隔行 12 列、每策略一行 12 列
        String[] mdLines = md.split("\n");
        int tableRows = 0;
        for (int i = 0; i < mdLines.length; i++) {
            if (mdLines[i].startsWith("| 策略")) {
                assertEquals(12, mdLines[i].split("\\|", -1).length - 2, "Markdown 表头应为 12 列");
                assertEquals(12, mdLines[i + 1].split("\\|", -1).length - 2, "Markdown 分隔行列数");
                for (int r = 0; r < results.size(); r++) {
                    assertEquals(12, mdLines[i + 2 + r].split("\\|", -1).length - 2, "Markdown 数据行应为 12 列");
                    tableRows++;
                }
            }
        }
        assertEquals(3, tableRows, "Markdown 表格应含 3 个策略行");
    }
}
