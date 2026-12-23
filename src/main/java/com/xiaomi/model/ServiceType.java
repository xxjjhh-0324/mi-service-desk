package com.xiaomi.model;

/**
 * 服务类型：时长与 SLA 时限。
 */
public record ServiceType(long id, String name, int durationMin, int slaHours) {
}