package com.xiaomi.web;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.service.ApiException;
import com.xiaomi.service.DispatchService;
import com.xiaomi.service.DispatchServiceImpl;
import com.xiaomi.service.FeedbackService;
import com.xiaomi.service.FeedbackServiceImpl;
import com.xiaomi.service.PartService;
import com.xiaomi.service.PartServiceImpl;
import com.xiaomi.service.WorkOrderService;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import javax.sql.DataSource;
import com.xiaomi.service.WorkOrderServiceImpl;

/**
 * /api/v1/orders/{id}、/{id}/timeline、/{id}/status、/{id}/dispatch-suggestion、/{id}/assign、/{id}/parts、/{id}/feedback。
 * Servlet 路径映射不支持中间通配，拦 /orders/* 后自己拆路径。
 */
@WebServlet("/api/v1/orders/*")
public class WorkOrderDetailServlet extends ApiServlet {

    private WorkOrderService workOrderService;
    private DispatchService dispatchService;
    private PartService partService;
    private FeedbackService feedbackService;

    @Override
    public void init() {
        DataSource dataSource = (DataSource) getServletContext().getAttribute(AppContextListener.ATTR_DATASOURCE);
        workOrderService = new WorkOrderServiceImpl(dataSource);
        dispatchService = new DispatchServiceImpl(dataSource);
        partService = new PartServiceImpl(dataSource);
        feedbackService = new FeedbackServiceImpl(dataSource);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = currentUser(request);
            String[] parts = splitPath(request);
            if (parts.length == 2) {
                JsonWriter.ok(response, workOrderService.detail(user, parseId(parts[1])));
                return;
            }
            if (parts.length == 3 && "timeline".equals(parts[2])) {
                JsonWriter.ok(response, workOrderService.timeline(user, parseId(parts[1])));
                return;
            }
            if (parts.length == 3 && "dispatch-suggestion".equals(parts[2])) {
                JsonWriter.ok(response, dispatchService.suggest(user, parseId(parts[1])));
                return;
            }
            if (parts.length == 3 && "parts".equals(parts[2])) {
                JsonWriter.ok(response, partService.listOrderParts(user, parseId(parts[1])));
                return;
            }
            if (parts.length == 3 && "feedback".equals(parts[2])) {
                JsonWriter.ok(response, feedbackService.find(user, parseId(parts[1])));
                return;
            }
            throw ApiException.notFound("接口不存在");
        });
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = currentUser(request);
            String[] parts = splitPath(request);
            if (parts.length == 3 && "status".equals(parts[2])) {
                StatusRequest body = readBody(request, StatusRequest.class);
                if (body.toStatus() == null || body.toStatus().isBlank()) {
                    throw ApiException.badRequest("toStatus 不能为空");
                }
                JsonWriter.ok(response, workOrderService.transition(user, parseId(parts[1]), body.toStatus(), body.note()));
                return;
            }
            if (parts.length == 3 && "assign".equals(parts[2])) {
                AssignRequest body = readBody(request, AssignRequest.class);
                JsonWriter.ok(response, dispatchService.assign(user, parseId(parts[1]),
                        body == null ? null : body.technicianId(), body == null ? null : body.reason()));
                return;
            }
            if (parts.length == 3 && "parts".equals(parts[2])) {
                PartService.PartCommand body = readBody(request, PartService.PartCommand.class);
                JsonWriter.ok(response, partService.operate(user, parseId(parts[1]), body));
                return;
            }
            if (parts.length == 3 && "feedback".equals(parts[2])) {
                FeedbackService.FeedbackCommand body = readBody(request, FeedbackService.FeedbackCommand.class);
                JsonWriter.ok(response, feedbackService.submit(user, parseId(parts[1]), body));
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
            throw ApiException.badRequest("工单 id 不合法");
        }
    }

    private CurrentUser currentUser(HttpServletRequest request) {
        return (CurrentUser) request.getSession(false).getAttribute(AuthFilter.ATTR_USER);
    }

    /** 状态流转请求体。 */
    public record StatusRequest(String toStatus, String note) {
    }

    /** 派单/改派请求体：technicianId 为空走自动派单。 */
    public record AssignRequest(Long technicianId, String reason) {
    }
}
