package com.xiaomi.web;

import com.xiaomi.model.ApiResponse;
import com.xiaomi.model.CurrentUser;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.IOException;
import java.util.Set;
import java.util.UUID;

/**
 * 登录校验 + 写操作 CSRF 校验。
 * /api/v1 下除健康检查和登录外，都需要已登录；非 GET 请求还要带 X-CSRF-Token。
 */
@WebFilter("/api/v1/*")
public class AuthFilter implements Filter {

    public static final String ATTR_USER = "mi.currentUser";
    public static final String ATTR_CSRF = "mi.csrfToken";
    public static final String CSRF_HEADER = "X-CSRF-Token";

    private static final Set<String> PUBLIC_PATHS = Set.of(
            "/api/v1/health",
            "/api/v1/auth/login");
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    /** 会话里没有 token 就发一个。 */
    public static String ensureCsrfToken(HttpSession session) {
        Object existing = session.getAttribute(ATTR_CSRF);
        if (existing instanceof String token) {
            return token;
        }
        String token = UUID.randomUUID().toString().replace("-", "");
        session.setAttribute(ATTR_CSRF, token);
        return token;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        String path = httpRequest.getRequestURI().substring(httpRequest.getContextPath().length());
        if (PUBLIC_PATHS.contains(path)) {
            chain.doFilter(request, response);
            return;
        }

        HttpSession session = httpRequest.getSession(false);
        Object user = session == null ? null : session.getAttribute(ATTR_USER);
        if (!(user instanceof CurrentUser)) {
            JsonWriter.write(httpResponse, HttpServletResponse.SC_UNAUTHORIZED,
                    ApiResponse.error(1002, "未登录或会话已过期", null));
            return;
        }

        if (!SAFE_METHODS.contains(httpRequest.getMethod())) {
            Object expected = session.getAttribute(ATTR_CSRF);
            String provided = httpRequest.getHeader(CSRF_HEADER);
            if (!(expected instanceof String token) || !token.equals(provided)) {
                JsonWriter.write(httpResponse, HttpServletResponse.SC_FORBIDDEN,
                        ApiResponse.error(1003, "CSRF 校验失败", null));
                return;
            }
        }
        chain.doFilter(request, response);
    }
}