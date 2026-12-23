package com.xiaomi.web;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.service.ApiException;
import com.xiaomi.service.DashboardService;
import com.xiaomi.service.DashboardServiceImpl;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * GET /api/v1/dashboard/summary?date=yyyy-MM-dd：指标看板（FR-M-06），店长与管理员可用。
 * date 省略时取今天（Asia/Shanghai）。
 */
@WebServlet("/api/v1/dashboard/summary")
public class DashboardServlet extends ApiServlet {

    private DashboardService dashboardService;

    @Override
    public void init() {
        DataSource dataSource = (DataSource) getServletContext().getAttribute(AppContextListener.ATTR_DATASOURCE);
        dashboardService = new DashboardServiceImpl(dataSource);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = (CurrentUser) request.getSession(false).getAttribute(AuthFilter.ATTR_USER);
            String text = request.getParameter("date");
            LocalDate date = null;
            if (text != null && !text.isBlank()) {
                try {
                    date = LocalDate.parse(text.trim());
                } catch (DateTimeParseException e) {
                    throw ApiException.badRequest("date 格式应为 yyyy-MM-dd");
                }
            }
            JsonWriter.ok(response, dashboardService.summary(user, date));
        });
    }
}
