package com.evcharging.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import com.evcharging.common.TimeSupport;
import com.evcharging.common.UtcLocalDateTimeSerializer;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.monitoring.dto.ReadingIngestRequest;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.service.MonitorReadingService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * 时间口径回归测试。
 *
 * 全组约定：时间点列统一 DATETIME(3)，库里存 UTC；接口用带偏移的 ISO-8601。
 * A 的数据源配置把连接会话强制成 UTC，因此应用侧任何 LocalDateTime.now()
 * 都会比库里的 NOW(3) 大 8 小时（JVM 是 Asia/Shanghai）。
 */
@SpringBootTest
@EnabledIfSystemProperty(named = "monitoring.mysql.tests", matches = "true")
@Transactional
class MonitoringTimeZoneTest {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> env("TEST_DB_URL",
                "jdbc:mysql://localhost:3306/ev_charging?useSSL=false&allowPublicKeyRetrieval=true"
                        + "&serverTimezone=Asia/Shanghai&characterEncoding=UTF-8"));
        registry.add("spring.datasource.username", () -> env("TEST_DB_USER", "ev_charging_dev"));
        registry.add("spring.datasource.password", () -> env("TEST_DB_PASSWORD", "ev2026dev"));
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        // 只有"未设置"才回落默认值；显式置空（如 root 无密码）保持原样
        return value == null ? fallback : value;
    }

    private static final CurrentActor ACTOR = new CurrentActor(
            43L, null, null,
            List.of("OPS"),
            List.of("monitoring:read", "monitoring:manage"),
            true, List.of());

    @Autowired
    private MonitorReadingService readingService;

    @Autowired
    private JdbcTemplate jdbc;

    /** 核心回归：应用时间必须与库 NOW() 一致，否则说明用了 JVM 本地时区。 */
    @Test
    void applicationNowMatchesDatabaseNow() {
        LocalDateTime dbNow = jdbc.queryForObject("SELECT NOW(3)", LocalDateTime.class);
        LocalDateTime appNow = TimeSupport.toDatabase(Instant.now());

        long diff = Math.abs(Duration.between(appNow, dbNow).getSeconds());
        assertThat(diff)
                .as("应用时间 %s 与库 NOW() %s 相差 %d 秒；超过 5 秒说明用了 JVM 本地时区",
                        appNow, dbNow, diff)
                .isLessThan(5);
    }

    /** 同一瞬时用不同偏移表达，落库后应得到同一个 UTC 值。 */
    @Test
    void ingestStoresUtcRegardlessOfCallerOffset() {
        OffsetDateTime shanghai = OffsetDateTime.of(2027, 6, 1, 12, 0, 0, 0, ZoneOffset.ofHours(8));

        MonitorReading saved = readingService.ingest(new ReadingIngestRequest(7L, null, shanghai,
                new BigDecimal("400.00"), null, new BigDecimal("20.00"), null, null, null), ACTOR);
        LocalDateTime stored = jdbc.queryForObject(
                "SELECT collected_at FROM monitor_reading WHERE id = " + saved.getId(),
                LocalDateTime.class);

        assertThat(stored)
                .as("上海 12:00+08:00 应落成 UTC 的 04:00")
                .isEqualTo(LocalDateTime.of(2027, 6, 1, 4, 0, 0));
    }

    /** 库内 UTC 序列化成带上海偏移的 ISO-8601，客户端才不会差 8 小时。 */
    @Test
    void serializerAddsShanghaiOffset() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        SimpleModule module = new SimpleModule();
        module.addSerializer(LocalDateTime.class, new UtcLocalDateTimeSerializer());
        mapper.registerModule(module);

        String json = mapper.writeValueAsString(LocalDateTime.of(2027, 6, 2, 4, 0, 0));
        // OffsetDateTime.toString 对整分省略秒位，这里断言含偏移与正确时刻即可
        assertThat(json).isEqualTo("\"2027-06-02T12:00+08:00\"");
    }
}
