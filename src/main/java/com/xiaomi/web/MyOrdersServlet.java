package com.xiaomi.web;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.service.WorkOrderService;
import com.xiaomi.service.WorkOrderServiceImpl;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import javax.sql.DataSource;

/**
 * GET /api/v1/orders/mine：顾客自己的工单列表（进度页 FR-C-05）。
 * 精确映射优先于 WorkOrderDetailServlet 的 /orders/*，所以不会把 mine 当成工单 id。
 */
@WebServlet("/api/v1/orders/mine")
public class MyOrdersServlet extends ApiServlet {

    private WorkOrderService workOrderService;

    @Override
    public void init() {
        DataSource dataSource = (DataSource) getServletContext().getAttribute(AppContextListener.ATTR_DATASOURCE);
        workOrderService = new WorkOrderServiceImpl(dataSource);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = (CurrentUser) request.getSession(false).getAttribute(AuthFilter.ATTR_USER);
            JsonWriter.ok(response, workOrderService.listMine(user));
        });
    }
}
