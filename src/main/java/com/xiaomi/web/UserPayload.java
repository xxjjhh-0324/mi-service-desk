package com.xiaomi.web;

import com.xiaomi.model.CurrentUser;

/**
 * 登录和 /me 返回给前端的会话信息：当前用户 + CSRF token。
 */
public record UserPayload(CurrentUser user, String csrfToken) {
}