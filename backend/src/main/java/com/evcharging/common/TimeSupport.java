package com.evcharging.common;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * 数据库存 UTC，业务自然日/月与峰谷时段按 Asia/Shanghai 解释。
 */
public final class TimeSupport {
    public static final ZoneOffset UTC = ZoneOffset.UTC;
    public static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    private TimeSupport() {
    }

    public static LocalDateTime toDatabase(Instant instant) {
        return LocalDateTime.ofInstant(instant, UTC);
    }

    public static Instant toInstant(LocalDateTime dateTime) {
        return dateTime.toInstant(UTC);
    }

    public static OffsetDateTime toClient(LocalDateTime dateTime) {
        return dateTime.toInstant(UTC).atZone(SHANGHAI).toOffsetDateTime();
    }

    public static OffsetDateTime toClient(Instant instant) {
        return instant.atZone(SHANGHAI).toOffsetDateTime();
    }

    public static Instant fromClient(OffsetDateTime dateTime) {
        return dateTime.toInstant();
    }

    public static LocalDateTime nowDatabase(java.time.Clock clock) {
        return toDatabase(clock.instant());
    }

    /** MySQL TIME 的 24:00:00 无法直接解析为 LocalTime，统一转换成午夜结束标记。 */
    public static ParsedTime parseTime(String value) {
        if (value == null) {
            return new ParsedTime(LocalTime.MIDNIGHT, true);
        }
        String text = value.trim();
        if (text.startsWith("24:00")) {
            return new ParsedTime(LocalTime.MIDNIGHT, true);
        }
        if (text.length() == 5) {
            text = text + ":00";
        }
        return new ParsedTime(LocalTime.parse(text), false);
    }

    public record ParsedTime(LocalTime time, boolean endOfDay) {
    }
}
