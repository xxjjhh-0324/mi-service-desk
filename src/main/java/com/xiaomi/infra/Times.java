package com.xiaomi.infra;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 时间统一用 Asia/Shanghai，对外输出 ISO 8601。
 */
public final class Times {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    public static final DateTimeFormatter ISO = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private Times() {
    }

    public static String iso(LocalDateTime time) {
        return time.atZone(ZONE).format(ISO);
    }

    /** 接受 "2026-12-16T09:00:00+08:00" 或 "2026-12-16T09:00" 两种写法。 */
    public static LocalDateTime parse(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("时间不能为空");
        }
        String value = text.trim();
        try {
            return OffsetDateTime.parse(value).atZoneSameInstant(ZONE).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            // 没有时区偏移，按本地时间处理
        }
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("时间格式应为 yyyy-MM-ddTHH:mm 或带时区的 ISO 8601");
        }
    }
}