package com.xiaomi.model;

/**
 * 数据库里的账号记录，含密码哈希，只在 service/dao 内部流转。
 */
public record UserAccount(long id, String username, String passwordHash, String displayName, Role role, boolean active) {
}