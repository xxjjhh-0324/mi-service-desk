package com.xiaomi.web;

import com.xiaomi.dao.UserDao;
import com.xiaomi.model.CurrentUser;
import com.xiaomi.service.ApiException;
import com.xiaomi.service.AuthService;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import javax.sql.DataSource;
import com.xiaomi.service.AuthServiceImpl;
import com.xiaomi.dao.UserDaoImpl;

/**
 * POST /api/v1/auth/login：校验用户名密码，成功后写入会话并返回 CSRF token。
 */
@WebServlet("/api/v1/auth/login")
public class LoginServlet extends ApiServlet {

    private AuthService authService;

    @Override
    public void init() {
        DataSource dataSource = (DataSource) getServletContext().getAttribute(AppContextListener.ATTR_DATASOURCE);
        authService = new AuthServiceImpl(new UserDaoImpl(dataSource));
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) {
        handle(response, () -> {
            LoginRequest body = readBody(request, LoginRequest.class);
            if (body.username() == null || body.username().isBlank()
                    || body.password() == null || body.password().isBlank()) {
                throw ApiException.badRequest("用户名和密码不能为空");
            }

            CurrentUser user = authService.login(body.username().trim(), body.password())
                    .orElseThrow(() -> ApiException.unauthorized("用户名或密码错误"));

            HttpSession oldSession = request.getSession(false);
            if (oldSession != null) {
                oldSession.invalidate();
            }
            HttpSession session = request.getSession(true);
            session.setAttribute(AuthFilter.ATTR_USER, user);
            String csrfToken = AuthFilter.ensureCsrfToken(session);

            JsonWriter.ok(response, new UserPayload(user, csrfToken));
        });
    }

    /** 登录请求体。 */
    public record LoginRequest(String username, String password) {
    }
}