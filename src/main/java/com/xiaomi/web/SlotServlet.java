package com.xiaomi.web;

import com.xiaomi.dao.ServiceTypeDao;
import com.xiaomi.dao.SlotDao;
import com.xiaomi.dao.StoreDao;
import com.xiaomi.service.ApiException;
import com.xiaomi.service.CatalogService;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import javax.sql.DataSource;
import com.xiaomi.service.CatalogServiceImpl;
import com.xiaomi.dao.StoreDaoImpl;
import com.xiaomi.dao.PartDaoImpl;
import com.xiaomi.dao.ServiceTypeDaoImpl;
import com.xiaomi.dao.SlotDaoImpl;

/**
 * GET /api/v1/stores/{id}/slots?date=yyyy-MM-dd：某店某天的时段与剩余容量。
 * Servlet 的路径映射不支持中间通配，所以拦 /stores/* 后自己拆路径。
 */
@WebServlet("/api/v1/stores/*")
public class SlotServlet extends ApiServlet {

    private CatalogService catalogService;

    @Override
    public void init() {
        DataSource dataSource = (DataSource) getServletContext().getAttribute(AppContextListener.ATTR_DATASOURCE);
        catalogService = new CatalogServiceImpl(new StoreDaoImpl(dataSource), new ServiceTypeDaoImpl(dataSource), new SlotDaoImpl(dataSource), new PartDaoImpl(dataSource));
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            String pathInfo = request.getPathInfo();
            String[] parts = pathInfo == null ? new String[0] : pathInfo.split("/");
            // 期望形如 "/{id}/slots"，拆开后是 ["", "{id}", "slots"]
            if (parts.length != 3 || !"slots".equals(parts[2])) {
                throw ApiException.notFound("接口不存在");
            }
            long storeId;
            try {
                storeId = Long.parseLong(parts[1]);
            } catch (NumberFormatException e) {
                throw ApiException.badRequest("门店 id 不合法");
            }
            JsonWriter.ok(response, catalogService.slots(storeId, request.getParameter("date")));
        });
    }
}