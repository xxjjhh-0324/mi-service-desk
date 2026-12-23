package com.xiaomi.web;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.service.ApiException;
import com.xiaomi.service.AppointmentService;
import com.xiaomi.service.WorkOrderService;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import javax.sql.DataSource;
import com.xiaomi.service.AppointmentServiceImpl;
import com.xiaomi.service.WorkOrderServiceImpl;

/**
 * /api/v1/appointments/{id}、/{id}/cancel、/{id}/reschedule、/{id}/check-in。
 * Servlet 路径映射不支持中间通配，拦 /appointments/* 后自己拆路径。
 */
@WebServlet("/api/v1/appointments/*")
public class AppointmentDetailServlet extends ApiServlet {

    private AppointmentService appointmentService;
    private WorkOrderService workOrderService;

    @Override
    public void init() {
        DataSource dataSource = (DataSource) getServletContext().getAttribute(AppContextListener.ATTR_DATASOURCE);
        appointmentService = new AppointmentServiceImpl(dataSource);
        workOrderService = new WorkOrderServiceImpl(dataSource);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = currentUser(request);
            String[] parts = splitPath(request);
            if (parts.length != 2) {
                throw ApiException.notFound("接口不存在");
            }
            JsonWriter.ok(response, appointmentService.detail(user, parseId(parts[1])));
        });
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = currentUser(request);
            String[] parts = splitPath(request);
            if (parts.length == 3 && "cancel".equals(parts[2])) {
                JsonWriter.ok(response, appointmentService.cancel(user, parseId(parts[1])));
                return;
            }
            if (parts.length == 3 && "reschedule".equals(parts[2])) {
                RescheduleRequest body = readBody(request, RescheduleRequest.class);
                if (body.slotStart() == null || body.slotStart().isBlank()) {
                    throw ApiException.badRequest("slotStart 不能为空");
                }
                JsonWriter.ok(response, appointmentService.reschedule(user, parseId(parts[1]), body.slotStart()));
                return;
            }
            if (parts.length == 3 && "check-in".equals(parts[2])) {
                JsonWriter.ok(response, workOrderService.checkIn(user, parseId(parts[1])));
                return;
            }
            throw ApiException.notFound("接口不存在");
        });
    }

    private String[] splitPath(HttpServletRequest request) {
        String pathInfo = request.getPathInfo();
        return pathInfo == null ? new String[0] : pathInfo.split("/");
    }

    private long parseId(String text) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("预约 id 不合法");
        }
    }

    private CurrentUser currentUser(HttpServletRequest request) {
        return (CurrentUser) request.getSession(false).getAttribute(AuthFilter.ATTR_USER);
    }

    /** 改约请求体。 */
    public record RescheduleRequest(String slotStart) {
    }
}