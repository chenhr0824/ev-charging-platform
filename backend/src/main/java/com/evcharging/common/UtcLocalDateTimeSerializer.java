package com.evcharging.common;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import java.io.IOException;
import java.time.LocalDateTime;

/**
 * 库内时间统一存 UTC 的 LocalDateTime 表示，直接序列化会丢掉偏移量，
 * 客户端拿到 "2026-11-15T01:30:00" 会按本地时区解析，显示比真实时间晚 8 小时。
 * 这里统一转成 Asia/Shanghai 的带偏移形式，与业务接口规范「接口时间带偏移」一致。
 */
public class UtcLocalDateTimeSerializer extends JsonSerializer<LocalDateTime> {

    @Override
    public void serialize(LocalDateTime value, JsonGenerator generator, SerializerProvider provider)
            throws IOException {
        if (value == null) {
            generator.writeNull();
            return;
        }
        generator.writeString(TimeSupport.toClient(value).toString());
    }
}