package com.evcharging.monitoring.service;

import com.evcharging.monitoring.entity.AlarmEvent;
import com.evcharging.monitoring.entity.AlarmRule;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.mapper.AlarmEventMapper;
import com.evcharging.monitoring.mapper.AlarmRuleMapper;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.mapper.MonitorReadingMapper;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 定时扫描：超时升级、离线告警、观察期恢复。
 *
 * 设计稿要求离线判定基于 A 的 charging_pile.last_heartbeat_at；该字段由 A 维护，
 * 本次 schema 尚未包含设备表，因此退化为使用本模块采集表的最大 collected_at。
 * 待 A 的表并入后改为读取 last_heartbeat_at，判定逻辑不变。
 */
@Component
public class AlarmScanScheduler {
    private static final Logger log = LoggerFactory.getLogger(AlarmScanScheduler.class);

    /** 设计稿固定的离线阈值：120 秒。 */
    private static final int OFFLINE_THRESHOLD_SECONDS = 120;

    /** 演示用固定场站快照，联调时替换为从 A 的设备归属读取。 */
    private static final long DEMO_STATION_ID = 9001L;

    private final DeviceAlarmMapper alarmMapper;
    private final AlarmRuleMapper ruleMapper;
    private final AlarmEventMapper eventMapper;
    private final MonitorReadingMapper readingMapper;

    public AlarmScanScheduler(DeviceAlarmMapper alarmMapper,
                              AlarmRuleMapper ruleMapper,
                              AlarmEventMapper eventMapper,
                              MonitorReadingMapper readingMapper) {
        this.alarmMapper = alarmMapper;
        this.ruleMapper = ruleMapper;
        this.eventMapper = eventMapper;
        this.readingMapper = readingMapper;
    }

    /** 超时未响应 → 升级并写事件。 */
    @Scheduled(fixedDelayString = "${monitoring.scan.overdue-interval-ms:30000}")
    @Transactional
    public void scanOverdue() {
        LocalDateTime now = LocalDateTime.now();
        List<DeviceAlarm> overdue = alarmMapper.findOverdue(now);
        for (DeviceAlarm alarm : overdue) {
            int nextLevel = (alarm.getEscalationLevel() == null ? 0 : alarm.getEscalationLevel()) + 1;
            if (alarmMapper.escalate(alarm.getId(), now, nextLevel) > 0) {
                AlarmEvent event = new AlarmEvent();
                event.setAlarmId(alarm.getId());
                event.setEventType("ESCALATED");
                event.setEventAt(now);
                event.setContent("首次响应超时，第 " + nextLevel + " 次升级，通知 OPS_SUPERVISOR");
                eventMapper.insert(event);
                log.info("告警 {} 超时升级到第 {} 级", alarm.getId(), nextLevel);
            }
        }
    }

    /** 心跳超阈值 → 生成 PILE_OFFLINE 告警（同一桩同一时刻只有一条活动告警）。 */
    @Scheduled(fixedDelayString = "${monitoring.scan.offline-interval-ms:30000}")
    @Transactional
    public void scanOffline() {
        AlarmRule rule = ruleMapper.findOfflineRule();
        if (rule == null) {
            return;
        }
        int threshold = rule.getOfflineThresholdSeconds() == null
                ? OFFLINE_THRESHOLD_SECONDS : rule.getOfflineThresholdSeconds();
        LocalDateTime now = LocalDateTime.now();

        List<MonitorReading> latest = readingMapper.findPileLatestAll();
        for (MonitorReading reading : latest) {
            LocalDateTime last = reading.getCollectedAt();
            if (last == null) {
                continue;
            }
            if (Duration.between(last, now).getSeconds() <= threshold) {
                continue;
            }
            if (alarmMapper.findActiveByKey(reading.getPileId(), null, rule.getAlarmCode()) != null) {
                continue;
            }
            DeviceAlarm alarm = new DeviceAlarm();
            alarm.setAlarmCode(rule.getAlarmCode());
            alarm.setRuleId(rule.getId());
            alarm.setStationIdSnapshot(DEMO_STATION_ID);
            alarm.setPileId(reading.getPileId());
            alarm.setAlarmLevel(rule.getAlarmLevel());
            alarm.setOccurredAt(last.plusSeconds(threshold));
            alarm.setResponseDeadline(alarm.getOccurredAt().plusMinutes(rule.getResponseMinutes()));
            alarm.setRecoveryCheckMinutes(rule.getRecoveryCheckMinutes());
            alarm.setStatus("OPEN");
            alarmMapper.insert(alarm);

            AlarmEvent event = new AlarmEvent();
            event.setAlarmId(alarm.getId());
            event.setEventType("CREATED");
            event.setEventAt(now);
            event.setContent("桩 " + reading.getPileId() + " 超过 " + threshold + " 秒未上报心跳");
            eventMapper.insert(event);
            log.info("桩 {} 离线，生成告警 {}", reading.getPileId(), alarm.getId());
        }
    }

    /** 观察期已满 → RECOVERED。 */
    @Scheduled(fixedDelayString = "${monitoring.scan.recovery-interval-ms:60000}")
    @Transactional
    public void scanRecovery() {
        LocalDateTime now = LocalDateTime.now();
        for (DeviceAlarm alarm : alarmMapper.findRecoveryDue(now)) {
            if (alarmMapper.markRecovered(alarm.getId(), alarm.getRecoveryCheckStartedAt(), now) > 0) {
                AlarmEvent event = new AlarmEvent();
                event.setAlarmId(alarm.getId());
                event.setEventType("RECOVERED");
                event.setEventAt(now);
                event.setContent("连续正常观察满 " + alarm.getRecoveryCheckMinutes() + " 分钟，告警恢复");
                eventMapper.insert(event);
                log.info("告警 {} 观察期满，置为 RECOVERED", alarm.getId());
            }
        }
    }
}