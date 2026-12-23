package com.xiaomi.web;

import com.xiaomi.infra.Json;
import com.xiaomi.job.JobScheduler;
import com.xiaomi.model.ApiResponse;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查：公开接口，验证数据库连通性并返回定时任务状态与版本。
 */
@WebServlet("/api/v1/health")
public class HealthServlet extends HttpServlet {

    private static final Logger log = LoggerFactory.getLogger(HealthServlet.class);

    private static final String VERSION = "1.0-SNAPSHOT";
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_OFFSET_DATE_TIME
            .withZone(ZoneId.of("Asia/Shanghai"));

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        DataSource dataSource = (DataSource) getServletContext().getAttribute(AppContextListener.ATTR_DATASOURCE);
        JobScheduler jobs = (JobScheduler) getServletContext().getAttribute(AppContextListener.ATTR_JOBS);

        boolean dbOk = checkDb(dataSource);
        Instant lastRun = jobs.lastRunAt();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("db", dbOk ? "ok" : "fail");
        data.put("job", lastRun == null ? "never" : ISO.format(lastRun));
        data.put("version", VERSION);

        response.setStatus(dbOk ? HttpServletResponse.SC_OK : HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setContentType("application/json;charset=UTF-8");
        if (dbOk) {
            Json.mapper().writeValue(response.getWriter(), ApiResponse.ok(data));
        } else {
            Json.mapper().writeValue(response.getWriter(),
                    ApiResponse.error(HttpServletResponse.SC_SERVICE_UNAVAILABLE, "db unavailable", data));
        }
    }

    private boolean checkDb(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT 1")) {
            return rs.next();
        } catch (Exception e) {
            log.warn("数据库连通性检查失败：{}", e.getMessage());
            return false;
        }
    }
}
