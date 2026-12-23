package com.xiaomi.web;

import com.xiaomi.model.CurrentUser;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * GET /api/v1/me：返回当前用户和 CSRF token。
 */
@WebServlet("/api/v1/me")
public class MeServlet extends ApiServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            HttpSession session = request.getSession(false);
            CurrentUser user = (CurrentUser) session.getAttribute(AuthFilter.ATTR_USER);
            JsonWriter.ok(response, new UserPayload(user, AuthFilter.ensureCsrfToken(session)));
        });
    }
}