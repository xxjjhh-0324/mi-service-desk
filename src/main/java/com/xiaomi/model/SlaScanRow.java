package com.xiaomi.model;

import java.time.LocalDateTime;

/**
 * SLA 扫描输入（BR-06 / FR-S-01）：未完结工单的计时要素。
 * slaHours 为服务/优先级对应的 SLA 小时数（sla_policy 优先，缺省用 service_type.sla_hours）。
 */
public record SlaScanRow(long id, String status, Long serviceTypeId, String priority,
                         LocalDateTime slaDueAt, int slaHours, boolean pauseOnWaitingParts) {
}