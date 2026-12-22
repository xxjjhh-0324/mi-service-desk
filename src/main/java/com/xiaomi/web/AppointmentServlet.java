package com.xiaomi.web;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.service.AppointmentService;
import com.xiaomi.service.ApiException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import javax.sql.DataSource;
import com.xiaomi.service.AppointmentServiceImpl;

/**
 * /api/v1/appointments：GET 我的预约列表，POST 创建预约。
 */
@WebServlet("/api/v1/appointments")
public class AppointmentServlet extends ApiServlet {

    private AppointmentService appointmentService;

    @Override
    public void init() {
        DataSource dataSource = (DataSource) getServletContext().getAttribute(AppContextListener.ATTR_DATASOURCE);
        appointmentService = new AppointmentServiceImpl(dataSource);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = currentUser(request);
            JsonWriter.ok(response, appointmentService.myAppointments(user));
        });
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = currentUser(request);
            CreateAppointmentRequest body = readBody(request, CreateAppointmentRequest.class);
            if (body.storeId() == null || body.serviceTypeId() == null
                    || body.slotStart() == null || body.slotStart().isBlank()) {
                throw ApiException.badRequest("storeId、serviceTypeId、slotStart 都不能为空");
            }
            AppointmentService.CreateCommand command = new AppointmentService.CreateCommand(
                    body.storeId(), body.serviceTypeId(), body.slotStart(), body.note());
            String idempotencyKey = request.getHeader("Idempotency-Key");
            JsonWriter.ok(response, appointmentService.create(user, command, idempotencyKey));
        });
    }

    private CurrentUser currentUser(HttpServletRequest request) {
        return (CurrentUser) request.getSession(false).getAttribute(AuthFilter.ATTR_USER);
    }

    /** 创建预约的请求体。 */
    public record CreateAppointmentRequest(Long storeId, Long serviceTypeId, String slotStart, String note) {
    }
}