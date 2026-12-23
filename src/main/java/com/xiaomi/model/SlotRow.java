package com.xiaomi.model;

import java.time.LocalDateTime;

/**
 * 数据库里的一条时段记录。
 */
public record SlotRow(LocalDateTime start, int capacity, int booked) {
}