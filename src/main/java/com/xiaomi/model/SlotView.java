package com.xiaomi.model;

/**
 * 对外返回的时段。available 为 false 表示已满或已过时间。
 */
public record SlotView(String slotStart, int capacity, int booked, int remaining, boolean available) {
}