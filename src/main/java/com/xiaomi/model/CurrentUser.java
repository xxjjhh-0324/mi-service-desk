package com.xiaomi.model;

/**
 * 登录后的当前用户。只带对外可见字段，不含密码哈希。
 */
public record CurrentUser(long id, String username, String displayName, Role role) {
}