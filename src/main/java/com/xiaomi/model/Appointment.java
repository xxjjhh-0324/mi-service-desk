package com.xiaomi.model;

import java.time.LocalDateTime;

/**
 * 数据库里的一条预约。
 */
public record Appointment(long id, long userId, long storeId, long serviceTypeId, LocalDateTime slotStart,
                          int durationMin, AppointmentStatus status, String note, String requestId,
                          LocalDateTime createdAt) {
}