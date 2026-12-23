package com.xiaomi.model;

import java.time.LocalDateTime;

/**
 * 指标统计用的一行工单：只取时间与归属字段（FR-M-06）。
 *
 * @param shortage 是否出现过 WAITING_PARTS（缺件）状态
 */
public record DashboardOrderRow(long id, Long technicianId, String status, LocalDateTime createdAt,
                                LocalDateTime startedAt, LocalDateTime finishedAt, LocalDateTime slaDueAt,
                                boolean shortage) {
}
