package com.xiaomi.web;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * POST /api/v1/auth/logout：销毁会话。
 */
@WebServlet("/api/v1/auth/logout")
public class LogoutServlet extends ApiServlet {

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            JsonWriter.ok(response, null);
        });
    }
}