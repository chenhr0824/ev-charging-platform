package com.evcharging.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.mapper.AlarmEventMapper;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.service.AlarmScanScheduler;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * 定时扫描逻辑测试。直接调用扫描方法，不依赖 @Scheduled 的触发时机，
 * 整个类在事务中执行并回滚。
 */
@SpringBootTest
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
        return value == null || value.isBlank() ? fallback : value;
    }

    @Autowired
    private AlarmScanScheduler scheduler;

    @Autowired
    private DeviceAlarmMapper alarmMapper;

    @Autowired
    private AlarmEventMapper eventMapper;

    @Test
    void scanOverdueEscalatesAndWritesEvent() {
        List<DeviceAlarm> before = alarmMapper.findOverdue(java.time.LocalDateTime.now());
        assertThat(before).isNotEmpty();

        DeviceAlarm target = before.get(0);
        int levelBefore = target.getEscalationLevel() == null ? 0 : target.getEscalationLevel();
        int eventsBefore = eventMapper.findByAlarmId(target.getId()).size();

        scheduler.scanOverdue();

        DeviceAlarm after = alarmMapper.findById(target.getId());
        assertThat(after.getEscalationLevel()).isGreaterThan(levelBefore);
        assertThat(after.getEscalatedAt()).isNotNull();
        assertThat(eventMapper.findByAlarmId(target.getId()).size()).isGreaterThan(eventsBefore);
    }

    @Test
    void scanOfflineCreatesAlarmForSilentPile() {
        // seed 的采集数据停在 2026-11-15，远超 120 秒阈值，扫描应生成离线告警
        int offlineBefore = countOfflineAlarms();
        scheduler.scanOffline();
        int offlineAfter = countOfflineAlarms();
        assertThat(offlineAfter).isGreaterThan(offlineBefore);
    }

    @Test
    void scanOfflineIsIdempotentWithinSameScan() {
        scheduler.scanOffline();
        int first = countOfflineAlarms();
        scheduler.scanOffline(); // 再扫一次，活动告警已存在，不应重复生成
        int second = countOfflineAlarms();
        assertThat(second).isEqualTo(first);
    }

    @Test
    void scanRecoveryClosesAlarmsWhoseObservationElapsed() {
        List<DeviceAlarm> due = alarmMapper.findRecoveryDue(java.time.LocalDateTime.now());
        assertThat(due).isNotEmpty();

        Long alarmId = due.get(0).getId();
        scheduler.scanRecovery();

        DeviceAlarm after = alarmMapper.findById(alarmId);
        assertThat(after.getStatus()).isEqualTo("RECOVERED");
        assertThat(after.getRecoveredAt()).isNotNull();
    }

    private int countOfflineAlarms() {
        return alarmMapper.findActiveList().stream()
                .filter(a -> "PILE_OFFLINE".equals(a.getAlarmCode()))
                .mapToInt(a -> 1)
                .sum();
    }
}