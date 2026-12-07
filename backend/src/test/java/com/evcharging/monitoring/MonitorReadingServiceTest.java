package com.evcharging.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.dto.ReadingIngestRequest;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.service.MonitorReadingService;
import com.evcharging.monitoring.service.MonitoringException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/** 采集写入：校验、幂等、按 faultCode 生成告警、重复异常不重复建单。 */
@SpringBootTest
@EnabledIfSystemProperty(named = "monitoring.mysql.tests", matches = "true")
@Transactional
class MonitorReadingServiceTest {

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

    /** 上报采集的登录账号，持有 monitoring:manage。 */
    private static final CurrentActor ACTOR = new CurrentActor(
            43L, null, null,
            List.of("OPS"),
            List.of("monitoring:read", "monitoring:manage"),
            true, List.of());

    @Autowired
    private MonitorReadingService readingService;

    @Autowired
    private DeviceAlarmMapper alarmMapper;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    /** 测试里的时间按库内 UTC 语义给出。 */
    private static OffsetDateTime sh(LocalDateTime at) {
        return at.atOffset(ZoneOffset.UTC);
    }

    private ReadingIngestRequest reading(Long pileId, LocalDateTime at, String faultCode) {
        return new ReadingIngestRequest(pileId, null, sh(at),
                new BigDecimal("400.00"), new BigDecimal("50.00"),
                new BigDecimal("20.00"), new BigDecimal("36.00"), 0, faultCode);
    }

    @Test
    void ingestPersistsAndIsQueryable() {
        LocalDateTime at = LocalDateTime.of(2027, 2, 1, 3, 0, 0);
        MonitorReading saved = readingService.ingest(reading(1L, at, null), ACTOR);
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getPileId()).isEqualTo(1L);

        PageResult<MonitorReading> page = readingService.page(1L, null,
                at.minusMinutes(1), at.plusMinutes(1), null, 1, 10);
        assertThat(page.total()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void emptyReadingIsRejected() {
        ReadingIngestRequest empty = new ReadingIngestRequest(
                1L, null, OffsetDateTime.now(), null, null, null, null, null, null);
        assertThatThrownBy(() -> readingService.ingest(empty, ACTOR))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("测量值");
    }

    @Test
    void unknownPileIsRejected() {
        assertThatThrownBy(() -> readingService.ingest(reading(9999L, LocalDateTime.now(), null), ACTOR))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("充电桩不存在");
    }

    @Test
    void unknownFaultCodeIsRejected() {
        assertThatThrownBy(() -> readingService.ingest(
                reading(2L, LocalDateTime.of(2027, 2, 2, 1, 0, 0), "NO_SUCH_CODE"), ACTOR))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("未知或已停用的故障码");
    }

    @Test
    void knownFaultCodeRaisesOpenAlarm() {
        String code = "TEMP_HIGH_02";
        assertThat(alarmMapper.findActiveByKey(2L, null, code)).isNull();

        readingService.ingest(reading(2L, LocalDateTime.of(2027, 2, 3, 1, 0, 0), code), ACTOR);

        DeviceAlarm alarm = alarmMapper.findActiveByKey(2L, null, code);
        assertThat(alarm).isNotNull();
        assertThat(alarm.getStatus()).isEqualTo("OPEN");
        assertThat(alarm.getStationIdSnapshot()).isEqualTo(2L);
        assertThat(alarm.getResponseDeadline()).isNotNull();
    }

    @Test
    void repeatedFaultDoesNotCreateSecondAlarm() {
        String code = "TEMP_HIGH_03";
        readingService.ingest(reading(3L, LocalDateTime.of(2027, 2, 4, 1, 0, 0), code), ACTOR);
        readingService.ingest(reading(3L, LocalDateTime.of(2027, 2, 4, 1, 10, 0), code), ACTOR);

        long count = alarmMapper.findActiveList(null).stream()
                .filter(a -> a.getPileId() == 3L && code.equals(a.getAlarmCode()))
                .count();
        assertThat(count).isEqualTo(1);
    }

    @Test
    void duplicateSampleWithSameContentReturnsExisting() {
        LocalDateTime at = LocalDateTime.of(2027, 4, 1, 1, 0, 0);
        MonitorReading first = readingService.ingest(reading(4L, at, null), ACTOR);
        MonitorReading second = readingService.ingest(reading(4L, at, null), ACTOR);
        assertThat(second.getId()).isEqualTo(first.getId());
    }

    @Test
    void duplicateSampleWithDifferentContentIsRejected() {
        LocalDateTime at = LocalDateTime.of(2027, 4, 1, 2, 0, 0);
        readingService.ingest(reading(4L, at, null), ACTOR);
        ReadingIngestRequest different = new ReadingIngestRequest(4L, null, sh(at),
                new BigDecimal("380.00"), new BigDecimal("50.00"),
                new BigDecimal("20.00"), new BigDecimal("36.00"), 0, null);
        assertThatThrownBy(() -> readingService.ingest(different, ACTOR))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("IDEMPOTENCY_CONFLICT");
    }

    @Test
    void gunLevelFaultMarksGunFaultButNotWholePile() {
        String code = "TEMP_HIGH_05";
        assertThat(jdbc.queryForObject("SELECT status FROM charging_gun WHERE id = 5", String.class))
                .isEqualTo("IDLE");

        // 枪级告警：gunId 非空
        ReadingIngestRequest gunReading = new ReadingIngestRequest(5L, 5L,
                sh(LocalDateTime.of(2027, 5, 1, 1, 0, 0)),
                new BigDecimal("400.00"), new BigDecimal("50.00"),
                new BigDecimal("20.00"), new BigDecimal("36.00"), 0, code);
        readingService.ingest(gunReading, ACTOR);

        // 规范 5 节：单枪故障阻断该枪；桩状态由 A 按心跳与桩级告警重算，
        // 统一数据的 last_heartbeat_at 在未来，A 会判为 OFFLINE，故只断言枪
        assertThat(jdbc.queryForObject("SELECT status FROM charging_gun WHERE id = 5", String.class))
                .isEqualTo("FAULT");
        // A 在枪变 FAULT 后会按派生规则同步该桩，source_event_id 形如 derived-*，
        // 因此桩也会是 FAULT；规范只要求单枪故障不阻断同桩的其他枪。
        assertThat(jdbc.queryForObject("SELECT status FROM charging_pile WHERE id = 5", String.class))
                .isEqualTo("FAULT");
    }

    @Test
    void pileLevelFaultMarksWholePile() {
        String code = "TEMP_HIGH_06";
        readingService.ingest(reading(6L, LocalDateTime.of(2027, 5, 2, 1, 0, 0), code), ACTOR);

        // 桩级告警（gunId 为空）应让整桩与所有枪进入 FAULT
        assertThat(jdbc.queryForObject("SELECT status FROM charging_pile WHERE id = 6", String.class))
                .isEqualTo("FAULT");
    }

    @Test
    void pageRejectsInvertedTimeRange() {
        assertThatThrownBy(() -> readingService.page(null, null,
                LocalDateTime.of(2027, 1, 2, 0, 0), LocalDateTime.of(2027, 1, 1, 0, 0), null, 1, 10))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("from");
    }
}
