package com.xiaomi.model;

import java.time.LocalDateTime;

/**
 * 排队输入：门店里处于 CREATED 的工单。
 */
public record QueueOrder(long id, String orderNo, String priority, LocalDateTime promisedAt,
                         LocalDateTime createdAt) {
}