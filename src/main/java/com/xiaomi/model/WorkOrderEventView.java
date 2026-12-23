package com.xiaomi.model;

/**
 * 工单时间线的一条事件。
 */
public record WorkOrderEventView(long id, long orderId, String eventType, String fromStatus, String toStatus,
                                 Long actorId, String actorName, String note, String createdAt) {
}
