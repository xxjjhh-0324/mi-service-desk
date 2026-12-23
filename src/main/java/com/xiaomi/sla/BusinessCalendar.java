package com.xiaomi.sla;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 营业时间日历（需求规格 BR-06）：纯函数，不碰数据库和 Servlet。
 * 营业时间周一至周六 09:00–18:00，周日休息；节假日表 P2 后置，本类不考虑。
 * SLA 小时数按营业时间累加，暂停/顺延也按营业分钟计算。
 */
public final class BusinessCalendar {

    public static final LocalTime OPEN = LocalTime.of(9, 0);
    public static final LocalTime CLOSE = LocalTime.of(18, 0);

    private BusinessCalendar() {
    }

    /** 从 start 起按营业时间累加 minutes 分钟，返回截止时刻。 */
    public static LocalDateTime addBusinessMinutes(LocalDateTime start, long minutes) {
        if (minutes <= 0) {
            return start;
        }
        LocalDateTime cursor = nextBusinessInstant(start);
        long remaining = minutes;
        while (true) {
            LocalDateTime close = cursor.toLocalDate().atTime(CLOSE);
            long available = Duration.between(cursor, close).toMinutes();
            if (remaining <= available) {
                return cursor.plusMinutes(remaining);
            }
            remaining -= available;
            cursor = nextBusinessInstant(close);
        }
    }

    /** [start, end) 之间的营业分钟数（不足 1 分钟按 0 计）。 */
    public static long businessMinutesBetween(LocalDateTime start, LocalDateTime end) {
        if (!end.isAfter(start)) {
            return 0;
        }
        long total = 0;
        LocalDateTime cursor = nextBusinessInstant(start);
        while (cursor.isBefore(end)) {
            LocalDateTime close = cursor.toLocalDate().atTime(CLOSE);
            LocalDateTime segmentEnd = end.isBefore(close) ? end : close;
            total += Duration.between(cursor, segmentEnd).toMinutes();
            cursor = nextBusinessInstant(close);
        }
        return total;
    }

    /** SLA 截止 = 创建时间 + slaHours 小时（按营业时间累加）。 */
    public static LocalDateTime slaDueAt(LocalDateTime createdAt, int slaHours) {
        return addBusinessMinutes(createdAt, (long) slaHours * 60);
    }

    /** 把时刻调到最近的营业时刻：营业中返回自身，未开门返回当天开门，已打烊或周日返回下个营业日开门。 */
    private static LocalDateTime nextBusinessInstant(LocalDateTime from) {
        LocalDate date = from.toLocalDate();
        LocalDateTime open = date.atTime(OPEN);
        LocalDateTime close = date.atTime(CLOSE);
        if (!isRestDay(date)) {
            if (from.isBefore(open)) {
                return open;
            }
            if (from.isBefore(close)) {
                return from;
            }
        }
        LocalDate next = date.plusDays(1);
        while (isRestDay(next)) {
            next = next.plusDays(1);
        }
        return next.atTime(OPEN);
    }

    /** 周日休息。 */
    private static boolean isRestDay(LocalDate date) {
        return date.getDayOfWeek() == java.time.DayOfWeek.SUNDAY;
    }
}