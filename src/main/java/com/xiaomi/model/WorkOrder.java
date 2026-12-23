package com.xiaomi.model;

import java.time.LocalDateTime;

/**
 * 工单表一行。
 */
public record WorkOrder(long id, Long appointmentId, long storeId, long customerId, Long serviceTypeId,
                        Long technicianId, WorkOrderStatus status, String priority,
                        LocalDateTime startedAt, LocalDateTime finishedAt, LocalDateTime slaDueAt,
                        LocalDateTime createdAt, LocalDateTime updatedAt) {
}