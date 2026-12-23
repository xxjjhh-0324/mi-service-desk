package com.xiaomi.web;

import com.xiaomi.infra.Json;
import com.xiaomi.model.CurrentUser;
import com.xiaomi.service.ApiException;
import com.xiaomi.simulation.SimulationService;
import com.xiaomi.simulation.SimulationService.SimulationReport;
import com.xiaomi.simulation.SimulationService.SimulationRequest;
import com.xiaomi.simulation.SimulationServiceImpl;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.format.DateTimeFormatter;

/**
 * POST /api/v1/admin/simulation/run：管理员跑仿真（规格 7.2 / 8.3 / 11）。
 * 请求体（均可省略）：{"strategies":["BASELINE_A",...],"days":30,"appointments":900,"seed":20261216}。
 * 引擎只产出字符串；CSV/Markdown 落盘在这里做，目录取系统属性 mi.simulation.dir，缺省为
 * ${user.home}/.mi-service-desk/simulation（写盘失败不影响接口返回，只在响应里标 null 路径）。
 */
@WebServlet("/api/v1/admin/simulation/run")
public class SimulationServlet extends ApiServlet {

    private static final Logger log = LoggerFactory.getLogger(SimulationServlet.class);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private SimulationService simulationService;

    @Override
    public void init() {
        simulationService = new SimulationServiceImpl();
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = (CurrentUser) request.getSession(false).getAttribute(AuthFilter.ATTR_USER);
            SimulationRequest body;
            try {
                body = Json.mapper().readValue(request.getInputStream(), SimulationRequest.class);
            } catch (IOException e) {
                throw ApiException.badRequest("请求体不是合法 JSON");
            }
            SimulationReport report = simulationService.run(user, body == null ? new SimulationRequest(null, null, null, null) : body);
            report = writeFiles(report);
            JsonWriter.ok(response, report);
        });
    }

    /** 把 CSV / Markdown 落到仿真目录；失败返回原报告（路径为 null）。 */
    private SimulationReport writeFiles(SimulationReport report) {
        try {
            Path dir = outputDir();
            Files.createDirectories(dir);
            String stamp = java.time.LocalDateTime.parse(report.generatedAt()).format(STAMP);
            Path csv = dir.resolve("simulation-" + stamp + ".csv");
            Path md = dir.resolve("simulation-" + stamp + ".md");
            Files.writeString(csv, report.csv(), StandardCharsets.UTF_8);
            Files.writeString(md, report.markdown(), StandardCharsets.UTF_8);
            return new SimulationReport(report.days(), report.appointments(), report.seed(), report.generatedAt(),
                    report.results(), report.csv(), report.markdown(), csv.toString(), md.toString());
        } catch (Exception e) {
            log.warn("仿真结果落盘失败：{}", e.getMessage());
            return report;
        }
    }

    private static Path outputDir() {
        String configured = System.getProperty("mi.simulation.dir");
        if (configured != null && !configured.isBlank()) {
            return Paths.get(configured);
        }
        return Paths.get(System.getProperty("user.home"), ".mi-service-desk", "simulation");
    }
}
