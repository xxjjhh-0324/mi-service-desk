package com.xiaomi.web;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.service.ApiException;
import com.xiaomi.service.WorkOrderService;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import javax.sql.DataSource;
import com.xiaomi.service.WorkOrderServiceImpl;

/**
 * /api/v1/orders：GET 工单池（可按状态过滤、分页）；POST walk-in 建单（FR-F-02）。
 */
@WebServlet("/api/v1/orders")
public class WorkOrderServlet extends ApiServlet {

    private WorkOrderService workOrderService;

    @Override
    public void init() {
        DataSource dataSource = (DataSource) getServletContext().getAttribute(AppContextListener.ATTR_DATASOURCE);
        workOrderService = new WorkOrderServiceImpl(dataSource);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = currentUser(request);
            Integer limit = parseOptionalInt(request.getParameter("limit"), "limit 不合法");
            Integer offset = parseOptionalInt(request.getParameter("offset"), "offset 不合法");
            JsonWriter.ok(response, workOrderService.list(user, request.getParameter("status"), limit, offset));
        });
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = currentUser(request);
            WalkInRequest body = readBody(request, WalkInRequest.class);
            if (body == null || body.storeId() == null || body.customerId() == null || body.serviceTypeId() == null) {
                throw ApiException.badRequest("storeId、customerId、serviceTypeId 都不能为空");
            }
            JsonWriter.ok(response, workOrderService.createWalkIn(user,
                    new WorkOrderService.WalkInCommand(body.storeId(), body.customerId(), body.serviceTypeId(),
                            body.priority(), body.note())));
        });
    }

    /** walk-in 建单请求体。 */
    public record WalkInRequest(Long storeId, Long customerId, Long serviceTypeId, String priority, String note) {
    }

    private Integer parseOptionalInt(String text, String message) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            throw ApiException.badRequest(message);
        }
    }

    private CurrentUser currentUser(HttpServletRequest request) {
        return (CurrentUser) request.getSession(false).getAttribute(AuthFilter.ATTR_USER);
    }
}
