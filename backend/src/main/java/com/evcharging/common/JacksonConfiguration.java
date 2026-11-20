package com.evcharging.common;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import java.math.BigDecimal;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 统一 JSON 口径：ID 输出字符串，金额/电量/单价按 DTO 的 scale 输出字符串，
 * 时间禁用时间戳格式，由 OffsetDateTime 输出带偏移量 ISO-8601；
 * 未经转换的 LocalDateTime（库内 UTC）也由 UtcLocalDateTimeSerializer 补上偏移量。
 */
@Configuration
public class JacksonConfiguration {
    @Bean
    Jackson2ObjectMapperBuilderCustomizer jsonCustomizer() {
        return builder -> {
            builder.serializerByType(Long.class, ToStringSerializer.instance);
            builder.serializerByType(Long.TYPE, ToStringSerializer.instance);
            builder.serializerByType(BigDecimal.class, ToStringSerializer.instance);
            builder.featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
            // 库内时间存 UTC，输出时补上 Asia/Shanghai 偏移量（接口规范要求带偏移的 ISO-8601）
            builder.serializerByType(java.time.LocalDateTime.class, new UtcLocalDateTimeSerializer());
        };
    }
}
