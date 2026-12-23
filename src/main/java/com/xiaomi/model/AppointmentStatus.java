package com.xiaomi.model;

/**
 * 预约状态，与数据库 appointment.status 一致。
 */
public enum AppointmentStatus {
    BOOKED,
    CHECKED_IN,
    CANCELLED,
    NO_SHOW,
    CLOSED
}