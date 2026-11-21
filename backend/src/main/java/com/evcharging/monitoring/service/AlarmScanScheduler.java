package com.evcharging.monitoring.service;

import com.evcharging.common.TimeSupport;
import com.evcharging.monitoring.dto.PileHeartbeat;
import com.evcharging.monitoring.entity.AlarmRule;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.mapper.AlarmRuleMapper;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.mapper.PileHeartbeatMapper;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 定时扫描：离线判定、超时升级、观察期恢复。
 *
 * 离线基准按规范 5 节：monitoringStartedAt 为空的筹备设备不扫描；
 * 否则取 lastHeartbeatAt 与 monitoringStartedAt 中较晚者为基准。
 * 阈值固定 120 秒且只取 alarmCode=PILE_OFFLINE 的规则，其他规则不参与离线判断。
 */
@Component
public class AlarmScanScheduler {
    private static final Logger log = LoggerFactory.getLogger(AlarmScanScheduler.class);
    private static final int OFFLINE_THRESHOLD_SECONDS = 120;

    private final DeviceAlarmMapper alarmMapper;
    private final AlarmRuleMapper ruleMapper;
    private final PileHeartbeatMapper pileMapper;
    private final AlarmService alarmService;

    public AlarmScanScheduler(DeviceAlarmMapper alarmMapper,
                              AlarmRuleMapper ruleMapper,
                              PileHeartbeatMapper pileMapper,
                              AlarmService alarmService) {
        this.alarmMapper = alarmMapper;
        this.ruleMapper = ruleMapper;
        this.pileMapper = pileMapper;
        this.alarmService = alarmService;
    }

    @Scheduled(fixedDelayString = "${monitoring.scan.overdue-interval-ms:30000}")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int scanOverdue() {
        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        List<DeviceAlarm> overdue = alarmMapper.findOverdue(now);
        int handled = 0;
        for (DeviceAlarm alarm : overdue) {
            int nextLevel = (alarm.getEscalationLevel() == null ? 0 : alarm.getEscalationLevel()) + 1;
            if (alarmMapper.escalate(alarm.getId(), now, nextLevel) > 0) {
                alarmService.writeEvent(alarm.getId(), "ESCALATED", null,
                        "首次响应超时，第 " + nextLevel + " 次升级，通知 OPS_SUPERVISOR");
                handled++;
            }
        }
        if (handled > 0) {
            log.info("超时升级 {} 条告警", handled);
        }
        return handled;
    }

    @Scheduled(initialDelayString = "${monitoring.scan.offline-start-delay-ms:0}", fixedDelayString = "${monitoring.scan.offline-interval-ms:30000}")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int scanOffline() {
        AlarmRule rule = ruleMapper.findOfflineRule();
        if (rule == null) {
            return 0;
        }
        int threshold = rule.getOfflineThresholdSeconds() == null
                ? OFFLINE_THRESHOLD_SECONDS : rule.getOfflineThresholdSeconds();
        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        int created = 0;

        for (PileHeartbeat candidate : pileMapper.findMonitorable()) {
            // 锁设备后重读，避免刚写入的新心跳被判成离线
            PileHeartbeat pile = pileMapper.findForUpdate(candidate.getPileId());
            if (pile == null) {
                continue;
            }
            LocalDateTime baseline = later(pile.getLastHeartbeatAt(), pile.getMonitoringStartedAt());
            if (baseline == null) {
                continue;
            }
            if (Duration.between(baseline, now).getSeconds() <= threshold) {
                continue;
            }
            if (alarmMapper.findActiveByKey(pile.getPileId(), null, rule.getAlarmCode()) != null) {
                continue;
            }
            DeviceAlarm alarm = new DeviceAlarm();
            alarm.setAlarmCode(rule.getAlarmCode());
            alarm.setRuleId(rule.getId());
            alarm.setStationIdSnapshot(pile.getStationId());
            alarm.setPileId(pile.getPileId());
            alarm.setAlarmLevel(rule.getAlarmLevel());
            alarm.setOccurredAt(baseline.plusSeconds(threshold));
            alarm.setResponseDeadline(alarm.getOccurredAt().plusMinutes(rule.getResponseMinutes()));
            alarm.setRecoveryCheckMinutes(rule.getRecoveryCheckMinutes());
            alarm.setStatus("OPEN");
            alarm.setEscalationLevel(0);
            alarmMapper.insert(alarm);
            alarmService.writeEvent(alarm.getId(), "CREATED", null,
                    "桩 " + pile.getPileId() + " 超过 " + threshold + " 秒未上报心跳");
            created++;
        }
        if (created > 0) {
            log.info("离线扫描生成 {} 条告警", created);
        }
        return created;
    }

    @Scheduled(fixedDelayString = "${monitoring.scan.recovery-interval-ms:60000}")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int scanRecovery() {
        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        int recovered = 0;
        for (DeviceAlarm alarm : alarmMapper.findRecoveryDue(now)) {
            if (alarmMapper.markRecovered(alarm.getId(), alarm.getRecoveryCheckStartedAt(), now) > 0) {
                alarmService.writeEvent(alarm.getId(), "RECOVERED", null,
                        "连续正常观察满 " + alarm.getRecoveryCheckMinutes() + " 分钟，告警恢复");
                recovered++;
            }
        }
        if (recovered > 0) {
            log.info("观察期满恢复 {} 条告警", recovered);
        }
        return recovered;
    }

    private LocalDateTime later(LocalDateTime a, LocalDateTime b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.isAfter(b) ? a : b;
    }
}
