package com.evcharging.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.dto.ReadingIngestRequest;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.service.MonitorReadingService;
import com.evcharging.monitoring.service.MonitoringException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/** 采集写入：校验、幂等、按 faultCode 生成告警、重复异常不重复建单。 */
@SpringBootTest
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
        return value == null || value.isBlank() ? fallback : value;
    }

    @Autowired
    private MonitorReadingService readingService;

    @Autowired
    private DeviceAlarmMapper alarmMapper;

    private ReadingIngestRequest reading(Long pileId, LocalDateTime at, String faultCode) {
        return new ReadingIngestRequest(pileId, null, at,
                new BigDecimal("400.00"), new BigDecimal("50.00"),
                new BigDecimal("20.00"), new BigDecimal("36.00"), 0, faultCode);
    }

    @Test
    void ingestPersistsAndIsQueryable() {
        LocalDateTime at = LocalDateTime.of(2027, 2, 1, 3, 0, 0);
        MonitorReading saved = readingService.ingest(reading(1L, at, null));
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getPileId()).isEqualTo(1L);

        PageResult<MonitorReading> page = readingService.page(1L, null,
                at.minusMinutes(1), at.plusMinutes(1), 1, 10);
        assertThat(page.total()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void emptyReadingIsRejected() {
        ReadingIngestRequest empty = new ReadingIngestRequest(
                1L, null, LocalDateTime.now(), null, null, null, null, null, null);
        assertThatThrownBy(() -> readingService.ingest(empty))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("测量值");
    }

    @Test
    void unknownPileIsRejected() {
        assertThatThrownBy(() -> readingService.ingest(reading(9999L, LocalDateTime.now(), null)))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("充电桩不存在");
    }

    @Test
    void unknownFaultCodeIsRejected() {
        assertThatThrownBy(() -> readingService.ingest(
                reading(2L, LocalDateTime.of(2027, 2, 2, 1, 0, 0), "NO_SUCH_CODE")))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("未知或已停用的故障码");
    }

    @Test
    void knownFaultCodeRaisesOpenAlarm() {
        String code = "TEMP_HIGH_02";
        assertThat(alarmMapper.findActiveByKey(2L, null, code)).isNull();

        readingService.ingest(reading(2L, LocalDateTime.of(2027, 2, 3, 1, 0, 0), code));

        DeviceAlarm alarm = alarmMapper.findActiveByKey(2L, null, code);
        assertThat(alarm).isNotNull();
        assertThat(alarm.getStatus()).isEqualTo("OPEN");
        assertThat(alarm.getStationIdSnapshot()).isEqualTo(2L);
        assertThat(alarm.getResponseDeadline()).isNotNull();
    }

    @Test
    void repeatedFaultDoesNotCreateSecondAlarm() {
        String code = "TEMP_HIGH_03";
        readingService.ingest(reading(3L, LocalDateTime.of(2027, 2, 4, 1, 0, 0), code));
        readingService.ingest(reading(3L, LocalDateTime.of(2027, 2, 4, 1, 10, 0), code));

        long count = alarmMapper.findActiveList().stream()
                .filter(a -> a.getPileId() == 3L && code.equals(a.getAlarmCode()))
                .count();
        assertThat(count).isEqualTo(1);
    }

    @Test
    void duplicateSampleWithSameContentReturnsExisting() {
        LocalDateTime at = LocalDateTime.of(2027, 4, 1, 1, 0, 0);
        MonitorReading first = readingService.ingest(reading(4L, at, null));
        MonitorReading second = readingService.ingest(reading(4L, at, null));
        assertThat(second.getId()).isEqualTo(first.getId());
    }

    @Test
    void duplicateSampleWithDifferentContentIsRejected() {
        LocalDateTime at = LocalDateTime.of(2027, 4, 1, 2, 0, 0);
        readingService.ingest(reading(4L, at, null));
        ReadingIngestRequest different = new ReadingIngestRequest(4L, null, at,
                new BigDecimal("380.00"), new BigDecimal("50.00"),
                new BigDecimal("20.00"), new BigDecimal("36.00"), 0, null);
        assertThatThrownBy(() -> readingService.ingest(different))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("READING_CONFLICT");
    }

    @Test
    void pageRejectsInvertedTimeRange() {
        assertThatThrownBy(() -> readingService.page(null, null,
                LocalDateTime.of(2027, 1, 2, 0, 0), LocalDateTime.of(2027, 1, 1, 0, 0), 1, 10))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("from");
    }
}
