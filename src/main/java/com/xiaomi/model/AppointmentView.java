package com.xiaomi.model;

/**
 * 对外返回的预约，已带上门店和服务名称。
 */
public record AppointmentView(long id, long storeId, String storeName, long serviceTypeId, String serviceName,
                              String slotStart, String slotEnd, int durationMin, String status, String note,
                              String createdAt) {
}