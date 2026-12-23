package com.xiaomi.simulation;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 营业分钟时钟（规格 §11.1，与业务规格 BR-06 对齐）：
 * 周一至周六 09:00–18:00 营业（540 分钟），周日休息；仿真里所有等待/超时/占用都用「营业分钟」计。
 * 每次 {@link #tick()} 前进 1 营业分钟，到 18:00 后跳到下一个营业日 09:00。
 */
final class BusinessClock {

    static final int OPEN_HOUR = 9;
    static final int CLOSE_HOUR = 18;
    static final int MINUTES_PER_DAY = (CLOSE_HOUR - OPEN_HOUR) * 60;

    private LocalDateTime current;

    BusinessClock(LocalDate startDate) {
        this.current = alignOpen(startDate);
    }

    /** 当前时刻（总在营业时段内）。 */
    LocalDateTime now() {
        return current;
    }

    /** 当前营业日的 09:00。 */
    LocalDateTime dayOpen() {
        return current.toLocalDate().atTime(OPEN_HOUR, 0);
    }

    /** 当前营业日的 18:00。 */
    LocalDateTime dayClose() {
        return current.toLocalDate().atTime(CLOSE_HOUR, 0);
    }

    /** 前进 1 营业分钟；到打烊后跳到下一个营业日 09:00。 */
    LocalDateTime tick() {
        current = current.plusMinutes(1);
        if (!current.isBefore(dayClose())) {
            current = nextOpen(current.toLocalDate().plusDays(1));
        }
        return current;
    }

    /** 从某日往后找最近的营业日 09:00（跳过周日）。 */
    static LocalDateTime alignOpen(LocalDate date) {
        return nextOpen(date);
    }

    /** 从 date 起（含）找第一个非周日的 09:00。 */
    static LocalDateTime nextOpen(LocalDate date) {
        LocalDate day = date;
        while (day.getDayOfWeek() == DayOfWeek.SUNDAY) {
            day = day.plusDays(1);
        }
        return day.atTime(OPEN_HOUR, 0);
    }
}
