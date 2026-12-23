package com.xiaomi.model;

/**
 * sla_policy 表一行：按服务类型 + 优先级给 SLA 小时数与等待备件是否暂停计时。
 */
public record SlaPolicy(long serviceTypeId, String priority, int hours, boolean pauseOnWaitingParts) {
}