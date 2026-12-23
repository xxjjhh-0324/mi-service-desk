package com.xiaomi.web;

import com.xiaomi.model.CurrentUser;
import com.xiaomi.service.ApiException;
import com.xiaomi.service.PartService;
import com.xiaomi.service.PartServiceImpl;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import javax.sql.DataSource;

/**
 * GET /api/v1/admin/parts?storeId=：门店备件库存（FR-M-07 查看库存 / FR-T-03 选件）。
 * 技师只能看本店，店长与管理员不限。
 */
@WebServlet("/api/v1/admin/parts")
public class AdminPartsServlet extends ApiServlet {

    private PartService partService;

    @Override
    public void init() {
        DataSource dataSource = (DataSource) getServletContext().getAttribute(AppContextListener.ATTR_DATASOURCE);
        partService = new PartServiceImpl(dataSource);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            CurrentUser user = currentUser(request);
            String text = request.getParameter("storeId");
            if (text == null || text.isBlank()) {
                throw ApiException.badRequest("storeId 不能为空");
            }
            long storeId;
            try {
                storeId = Long.parseLong(text.trim());
            } catch (NumberFormatException e) {
                throw ApiException.badRequest("storeId 不合法");
            }
            JsonWriter.ok(response, partService.listStock(user, storeId));
        });
    }

    private CurrentUser currentUser(HttpServletRequest request) {
        return (CurrentUser) request.getSession(false).getAttribute(AuthFilter.ATTR_USER);
    }
}
