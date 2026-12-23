package com.xiaomi.web;

import com.xiaomi.dao.ServiceTypeDao;
import com.xiaomi.dao.SlotDao;
import com.xiaomi.dao.StoreDao;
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
 * GET /api/v1/services：服务类型列表。
 */
@WebServlet("/api/v1/services")
public class ServiceServlet extends ApiServlet {

    private CatalogService catalogService;

    @Override
    public void init() {
        DataSource dataSource = (DataSource) getServletContext().getAttribute(AppContextListener.ATTR_DATASOURCE);
        catalogService = new CatalogServiceImpl(new StoreDaoImpl(dataSource), new ServiceTypeDaoImpl(dataSource), new SlotDaoImpl(dataSource), new PartDaoImpl(dataSource));
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> JsonWriter.ok(response, catalogService.services()));
    }
}