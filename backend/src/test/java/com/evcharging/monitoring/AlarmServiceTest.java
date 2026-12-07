package com.evcharging.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.AlarmEvent;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.service.AlarmService;
import com.evcharging.monitoring.service.MonitoringException;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/** 告警查询与确认。统一数据中 11-20 为 PROCESSING，1-10 为 CLOSED。 */
@SpringBootTest
@EnabledIfSystemProperty(named = "monitoring.mysql.tests", matches = "true")
@Transactional
class AlarmServiceTest {
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;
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

    @Autowired
    private AlarmService alarmService;

    @Test
    void acknowledgeMovesOpenAlarmToAcknowledged() {
        jdbc.update("UPDATE device_alarm SET status='OPEN', acknowledged_at=NULL WHERE id=?", 11);
        DeviceAlarm updated = alarmService.acknowledge(11L, 44L, "测试确认");
        assertThat(updated.getStatus()).isEqualTo("ACKNOWLEDGED");
        assertThat(updated.getAcknowledgedAt()).isNotNull();
    }

    @Test
    void acknowledgeTwiceIsRejected() {
        jdbc.update("UPDATE device_alarm SET status='OPEN', acknowledged_at=NULL WHERE id=?", 12);
        alarmService.acknowledge(12L, 44L, "第一次");
        assertThatThrownBy(() -> alarmService.acknowledge(12L, 44L, "第二次"))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("STATE_CONFLICT");
    }

    @Test
    void acknowledgeClosedAlarmIsRejected() {
        assertThatThrownBy(() -> alarmService.acknowledge(1L, 44L, null))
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
        PageResult<DeviceAlarm> open = alarmService.page(null, null, null, "PROCESSING", null, null, null, null, 1, 50);
        assertThat(open.items()).isNotEmpty();
        assertThat(open.items()).allMatch(a -> "PROCESSING".equals(a.getStatus()));

        PageResult<DeviceAlarm> major = alarmService.page(null, null, null, null, "MAJOR", null, null, null, 1, 50);
        assertThat(major.items()).allMatch(a -> "MAJOR".equals(a.getAlarmLevel()));
    }

    @Test
    void pageFiltersByTimeRange() {
        LocalDateTime from = LocalDateTime.of(2026, 11, 1, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 11, 3, 0, 0);
        PageResult<DeviceAlarm> page = alarmService.page(null, null, null, null, null, from, to, null, 1, 50);
        assertThat(page.total()).isEqualTo(20);
    }

    @Test
    void pageRejectsInvertedTimeRange() {
        assertThatThrownBy(() -> alarmService.page(null, null, null, null, null,
                LocalDateTime.of(2026, 11, 3, 0, 0), LocalDateTime.of(2026, 11, 1, 0, 0), null, 1, 10))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("INVALID_TIME_RANGE");
    }

    @Test
    void pageSizeIsCappedAt100() {
        PageResult<DeviceAlarm> page = alarmService.page(null, null, null, null, null, null, null, null, 1, 999);
        assertThat(page.pageSize()).isEqualTo(100);
    }

    /** 运营商范围：平台角色传 null 看全量，运营商账号只看自己的场站。 */
    @Test
    void pageIsScopedByOperatorIds() {
        // 统一数据里 station.id 与 operator.id 一一对应，告警 11-20 分属运营商 11-20
        PageResult<DeviceAlarm> all = alarmService.page(null, null, null, null, null, null, null, null, 1, 100);
        assertThat(all.total()).isGreaterThan(1);

        PageResult<DeviceAlarm> onlyOne = alarmService.page(null, null, null, null, null, null, null, List.of(20L), 1, 100);
        assertThat(onlyOne.items()).isNotEmpty();
        assertThat(onlyOne.items()).allSatisfy(a -> assertThat(a.getStationIdSnapshot()).isEqualTo(20L));

        // 空范围表示没有授权任何运营商，必须返回空集而不是全量
        PageResult<DeviceAlarm> none = alarmService.page(null, null, null, null, null, null, null, List.of(), 1, 100);
        assertThat(none.total()).isZero();
    }

    /** 活动告警列表同样按运营商收敛。 */
    @Test
    void activeListIsScopedByOperatorIds() {
        List<DeviceAlarm> all = alarmService.activeList(null);
        assertThat(all).isNotEmpty();

        List<DeviceAlarm> scoped = alarmService.activeList(List.of(19L, 20L));
        assertThat(scoped).isNotEmpty();
        assertThat(scoped).allSatisfy(a ->
                assertThat(a.getStationIdSnapshot()).isIn(19L, 20L));

        assertThat(alarmService.activeList(List.of())).isEmpty();
    }
}
