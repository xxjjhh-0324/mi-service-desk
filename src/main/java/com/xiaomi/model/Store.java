package com.xiaomi.model;

/**
 * 门店。openTime / closeTime 为 "HH:mm"。
 */
public record Store(long id, String name, String address, String openTime, String closeTime, int slotMinutes) {
}