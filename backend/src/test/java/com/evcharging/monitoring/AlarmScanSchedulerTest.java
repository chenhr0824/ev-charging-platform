package com.evcharging.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import com.evcharging.common.TimeSupport;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.service.AlarmScanScheduler;
import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * 定时扫描。统一数据的心跳时间在 2026-12-03（未来），
 * 因此每个用例先用 JdbcTemplate 把基准改到过去，再触发扫描。
 */
@SpringBootTest
@EnabledIfSystemProperty(named = "monitoring.mysql.tests", matches = "true")
@Transactional
class AlarmScanSchedulerTest {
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
    private AlarmScanScheduler scheduler;

    @Autowired
    private DeviceAlarmMapper alarmMapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void offlineScanCreatesAlarmForSilentPile() {
        // 桩 5：把心跳推到 10 分钟前，且先清掉它可能存在的活动离线告警
        jdbc.update("UPDATE charging_pile SET last_heartbeat_at = ?, monitoring_started_at = ? WHERE id = 5",
                TimeSupport.toDatabase(Instant.now()).minusMinutes(10), TimeSupport.toDatabase(Instant.now()).minusDays(30));
        jdbc.update("UPDATE device_alarm SET status = 'CLOSED', closed_at = NOW(3) "
                + "WHERE pile_id = 5 AND alarm_code = 'PILE_OFFLINE' AND status IN ('OPEN','ACKNOWLEDGED','PROCESSING')");

        int created = scheduler.scanOffline();
        assertThat(created).isGreaterThanOrEqualTo(1);

        DeviceAlarm alarm = alarmMapper.findActiveByKey(5L, null, "PILE_OFFLINE");
        assertThat(alarm).isNotNull();
        assertThat(alarm.getStatus()).isEqualTo("OPEN");
        assertThat(alarm.getStationIdSnapshot()).isEqualTo(5L);
    }

    @Test
    void offlineScanIsIdempotent() {
        jdbc.update("UPDATE charging_pile SET last_heartbeat_at = ?, monitoring_started_at = ? WHERE id = 6",
                TimeSupport.toDatabase(Instant.now()).minusMinutes(10), TimeSupport.toDatabase(Instant.now()).minusDays(30));
        jdbc.update("UPDATE device_alarm SET status = 'CLOSED', closed_at = NOW(3) "
                + "WHERE pile_id = 6 AND alarm_code = 'PILE_OFFLINE' AND status IN ('OPEN','ACKNOWLEDGED','PROCESSING')");

        scheduler.scanOffline();
        int second = scheduler.scanOffline();
        assertThat(second).isZero();
    }

    @Test
    void freshHeartbeatIsNotTreatedAsOffline() {
        jdbc.update("UPDATE charging_pile SET last_heartbeat_at = ? WHERE id = 7", TimeSupport.toDatabase(Instant.now()));
        jdbc.update("UPDATE device_alarm SET status = 'CLOSED', closed_at = NOW(3) "
                + "WHERE pile_id = 7 AND alarm_code = 'PILE_OFFLINE' AND status IN ('OPEN','ACKNOWLEDGED','PROCESSING')");

        scheduler.scanOffline();
        assertThat(alarmMapper.findActiveByKey(7L, null, "PILE_OFFLINE")).isNull();
    }

    @Test
    void pileWithoutMonitoringStartIsSkipped() {
        jdbc.update("UPDATE charging_pile SET monitoring_started_at = NULL, last_heartbeat_at = ? WHERE id = 8",
                TimeSupport.toDatabase(Instant.now()).minusMinutes(30));

        scheduler.scanOffline();
        assertThat(alarmMapper.findActiveByKey(8L, null, "PILE_OFFLINE")).isNull();
    }

    @Test
    void overdueScanEscalates() {
        // 把告警 11 的响应截止推到过去，且保持未确认
        // chk_alarm_deadline 要求 deadline 晚于 occurred_at，两者一起前移
        jdbc.update("UPDATE device_alarm SET occurred_at = ?, response_deadline = ?, "
                + "status = 'OPEN', acknowledged_at = NULL WHERE id = 11",
                TimeSupport.toDatabase(Instant.now()).minusHours(2), TimeSupport.toDatabase(Instant.now()).minusMinutes(5));

        int handled = scheduler.scanOverdue();
        assertThat(handled).isGreaterThanOrEqualTo(1);

        DeviceAlarm after = alarmMapper.findById(11L);
        assertThat(after.getEscalationLevel()).isGreaterThan(0);
        assertThat(after.getEscalatedAt()).isNotNull();
    }

    @Test
    void escalationWaitsForEscalateAfterMinutes() {
        // 规则 escalate_after_minutes=30：发生 20 分钟后即使超过响应截止也不升级
        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        jdbc.update("UPDATE device_alarm SET occurred_at = ?, response_deadline = ?, "
                + "status = 'OPEN', acknowledged_at = NULL, escalation_level = 0 WHERE id = 14",
                now.minusMinutes(20), now.minusMinutes(10));
        scheduler.scanOverdue();
        assertThat(alarmMapper.findById(14L).getEscalationLevel()).isZero();
    }

    @Test
    void escalationFiresAfterEscalateWindow() {
        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        jdbc.update("UPDATE device_alarm SET occurred_at = ?, response_deadline = ?, "
                + "status = 'OPEN', acknowledged_at = NULL, escalation_level = 0 WHERE id = 15",
                now.minusMinutes(40), now.minusMinutes(30));
        scheduler.scanOverdue();
        assertThat(alarmMapper.findById(15L).getEscalationLevel()).isGreaterThan(0);
    }

    @Test
    void escalationDoesNotRepeatWithinSameWindow() {
        // 同一轮扫描之后立即再扫，不能因为 occurred_at 早已过期就把级别一路抬高
        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        jdbc.update("UPDATE device_alarm SET occurred_at = ?, response_deadline = ?, "
                + "status = 'OPEN', acknowledged_at = NULL, escalation_level = 0, escalated_at = NULL WHERE id = 16",
                now.minusMinutes(40), now.minusMinutes(30));
        scheduler.scanOverdue();
        int afterFirst = alarmMapper.findById(16L).getEscalationLevel();
        assertThat(afterFirst).isEqualTo(1);

        scheduler.scanOverdue();
        assertThat(alarmMapper.findById(16L).getEscalationLevel()).isEqualTo(afterFirst);
    }

    @Test
    void recoveryScanClosesObservationThatElapsed() {
        // 造一条 PROCESSING 且观察期满的告警
        // chk_alarm_ack_time 要求 PROCESSING 必须有 acknowledged_at
        // occurred_at 要早于 recovery_check_started_at，两者一起前移
        jdbc.update("UPDATE device_alarm SET status = 'PROCESSING', occurred_at = ?, "
                + "response_deadline = ?, acknowledged_at = ?, recovery_check_started_at = ?, "
                + "recovered_at = NULL, closed_at = NULL WHERE id = 12",
                TimeSupport.toDatabase(Instant.now()).minusHours(3), TimeSupport.toDatabase(Instant.now()).minusHours(2),
                TimeSupport.toDatabase(Instant.now()).minusHours(2), TimeSupport.toDatabase(Instant.now()).minusMinutes(30));

        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        jdbc.update("UPDATE charging_pile SET last_heartbeat_at=? WHERE id=12", now);
        for (int i = 30; i >= 0; i--) {
            jdbc.update("INSERT INTO monitor_reading(pile_id,gun_id,collected_at,power_kw) VALUES(12,12,?,1)", now.minusMinutes(i));
        }
        // 观察候选必须仍有已复核的有效工单，取消派单后不能靠旧计时自动恢复。
        jdbc.update("UPDATE maintenance_work_order SET status='VERIFIED', accepted_at=?, arrived_at=?, repaired_at=?, verified_at=? WHERE id=12",
                now.minusHours(1), now.minusMinutes(50), now.minusMinutes(40), now.minusMinutes(30));
        int recovered = scheduler.scanRecovery();
        assertThat(recovered).isGreaterThanOrEqualTo(1);

        DeviceAlarm after = alarmMapper.findById(12L);
        assertThat(after.getStatus()).isEqualTo("RECOVERED");
        assertThat(after.getRecoveredAt()).isNotNull();
    }

    @Test
    void recoveryScanSkipsObservationStillRunning() {
        jdbc.update("UPDATE device_alarm SET status = 'PROCESSING', occurred_at = ?, "
                + "response_deadline = ?, acknowledged_at = ?, recovery_check_started_at = ?, "
                + "recovered_at = NULL WHERE id = 13",
                TimeSupport.toDatabase(Instant.now()).minusHours(3), TimeSupport.toDatabase(Instant.now()).minusHours(2),
                TimeSupport.toDatabase(Instant.now()).minusHours(2), TimeSupport.toDatabase(Instant.now()).minusMinutes(1));

        scheduler.scanRecovery();
        assertThat(alarmMapper.findById(13L).getStatus()).isEqualTo("PROCESSING");
    }
}
