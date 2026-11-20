package com.evcharging.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.AlarmEvent;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.service.AlarmService;
import com.evcharging.monitoring.service.MonitoringException;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/** 告警查询与确认。统一数据中 11-20 为 OPEN，1-10 为 CLOSED。 */
@SpringBootTest
@Transactional
class AlarmServiceTest {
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
    private AlarmService alarmService;

    @Test
    void acknowledgeMovesOpenAlarmToAcknowledged() {
        DeviceAlarm updated = alarmService.acknowledge(11L, 41L, "测试确认");
        assertThat(updated.getStatus()).isEqualTo("ACKNOWLEDGED");
        assertThat(updated.getAcknowledgedAt()).isNotNull();
    }

    @Test
    void acknowledgeTwiceIsRejected() {
        alarmService.acknowledge(12L, 41L, "第一次");
        assertThatThrownBy(() -> alarmService.acknowledge(12L, 41L, "第二次"))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("STATE_CONFLICT");
    }

    @Test
    void acknowledgeClosedAlarmIsRejected() {
        assertThatThrownBy(() -> alarmService.acknowledge(1L, 41L, null))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("STATE_CONFLICT");
    }

    @Test
    void detailReturns404ForMissingAlarm() {
        assertThatThrownBy(() -> alarmService.detail(999999L))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("RESOURCE_NOT_FOUND");
    }

    @Test
    void eventsArePaged() {
        PageResult<AlarmEvent> page = alarmService.events(11L, 1, 5);
        assertThat(page.pageSize()).isEqualTo(5);
        assertThat(page.total()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void pageFiltersByStatusAndLevel() {
        PageResult<DeviceAlarm> open = alarmService.page(null, null, null, "OPEN", null, null, null, 1, 50);
        assertThat(open.items()).isNotEmpty();
        assertThat(open.items()).allMatch(a -> "OPEN".equals(a.getStatus()));

        PageResult<DeviceAlarm> major = alarmService.page(null, null, null, null, "MAJOR", null, null, 1, 50);
        assertThat(major.items()).allMatch(a -> "MAJOR".equals(a.getAlarmLevel()));
    }

    @Test
    void pageFiltersByTimeRange() {
        LocalDateTime from = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 12, 3, 0, 0);
        PageResult<DeviceAlarm> page = alarmService.page(null, null, null, null, null, from, to, 1, 50);
        assertThat(page.total()).isEqualTo(20);
    }

    @Test
    void pageRejectsInvertedTimeRange() {
        assertThatThrownBy(() -> alarmService.page(null, null, null, null, null,
                LocalDateTime.of(2026, 12, 3, 0, 0), LocalDateTime.of(2026, 12, 1, 0, 0), 1, 10))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("INVALID_TIME_RANGE");
    }

    @Test
    void pageSizeIsCappedAt100() {
        PageResult<DeviceAlarm> page = alarmService.page(null, null, null, null, null, null, null, 1, 999);
        assertThat(page.pageSize()).isEqualTo(100);
    }
}