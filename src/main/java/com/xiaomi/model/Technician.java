package com.xiaomi.model;

import java.time.LocalDateTime;

/**
 * technician 表一行。
 */
public record Technician(long id, long userId, long storeId, String displayName, boolean active,
                         int maxLoad, LocalDateTime lastAssignedAt) {
}