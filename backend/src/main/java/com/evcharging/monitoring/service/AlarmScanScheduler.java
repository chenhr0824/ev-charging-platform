package com.evcharging.monitoring.service;

import com.evcharging.assets.service.facade.AssetFacade;
import com.evcharging.common.TimeSupport;
import com.evcharging.monitoring.dto.PileHeartbeat;
import com.evcharging.monitoring.entity.AlarmRule;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.mapper.AlarmRuleMapper;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.mapper.PileHeartbeatMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 定时扫描：离线判定、超时升级、观察期恢复。
 *
 * 离线基准按规范 5 节：monitoringStartedAt 为空的筹备设备不扫描；
 * 否则取 lastHeartbeatAt 与 monitoringStartedAt 中较晚者为基准。
 * 只使用已启用的 PILE_OFFLINE 规则所配置的正数阈值。
 */
@Component
public class AlarmScanScheduler {
    private static final Logger log = LoggerFactory.getLogger(AlarmScanScheduler.class);
    private final DeviceAlarmMapper alarmMapper;
    private final AlarmRuleMapper ruleMapper;
    private final PileHeartbeatMapper pileMapper;
    private final AlarmService alarmService;
    private final AssetFacade assetFacade;
    private final TransactionTemplate offlineTransaction;
    private final MonitoringDeviceService devices;
    private final RecoveryCheckService recovery;

    public AlarmScanScheduler(DeviceAlarmMapper alarmMapper,
                              AlarmRuleMapper ruleMapper,
                              PileHeartbeatMapper pileMapper,
                              AlarmService alarmService,
                              AssetFacade assetFacade,
                              PlatformTransactionManager transactionManager,
                              MonitoringDeviceService devices, RecoveryCheckService recovery) {
        this.alarmMapper = alarmMapper;
        this.ruleMapper = ruleMapper;
        this.pileMapper = pileMapper;
        this.alarmService = alarmService;
        this.assetFacade = assetFacade;
        this.devices = devices;
        this.recovery = recovery;
        this.offlineTransaction = new TransactionTemplate(transactionManager);
        this.offlineTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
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
    public int scanOffline() {
        Integer threshold = offlineThreshold(ruleMapper.findOfflineRule());
        if (threshold == null) {
            return 0;
        }
        Instant checkedAt = Instant.now();
        LocalDateTime now = TimeSupport.toDatabase(checkedAt);
        int created = 0;

        for (PileHeartbeat candidate : pileMapper.findMonitorable()) {
            if (timedOutBaseline(candidate, now, threshold) == null) {
                continue;
            }
            // 每桩提交后再处理下一台，释放当前运营商锁以兼容跨运营商迁移。
            if (Boolean.TRUE.equals(offlineTransaction.execute(
                    status -> scanTimedOutPile(candidate.getPileId(), checkedAt, now)))) {
                created++;
            }
        }
        if (created > 0) {
            log.info("离线扫描生成 {} 条告警", created);
        }
        return created;
    }

    private boolean scanTimedOutPile(long pileId, Instant checkedAt, LocalDateTime now) {
        // 与 B 开停充使用同一设备锁顺序。持锁后复查规则、心跳及档案变更。
        assetFacade.lockDeviceContext(pileId, null);
        PileHeartbeat pile = pileMapper.findForUpdate(pileId);
        AlarmRule rule = ruleMapper.findOfflineRule();
        Integer threshold = offlineThreshold(rule);
        LocalDateTime baseline = threshold == null ? null : timedOutBaseline(pile, now, threshold);
        if (baseline == null) {
            return false;
        }
        if (alarmMapper.findActiveByKey(pileId, null, rule.getAlarmCode()) != null) {
            return false;
        }
        DeviceAlarm alarm = new DeviceAlarm();
        alarm.setAlarmCode(rule.getAlarmCode());
        alarm.setRuleId(rule.getId());
        alarm.setStationIdSnapshot(pile.getStationId());
        alarm.setPileId(pileId);
        alarm.setAlarmLevel(rule.getAlarmLevel());
        alarm.setOccurredAt(baseline.plusSeconds(threshold));
        alarm.setResponseDeadline(alarm.getOccurredAt().plusMinutes(rule.getResponseMinutes()));
        alarm.setRecoveryCheckMinutes(rule.getRecoveryCheckMinutes());
        alarm.setStatus("OPEN");
        alarm.setEscalationLevel(0);
        alarmMapper.insert(alarm);
        alarmService.writeEvent(alarm.getId(), "CREATED", null,
                "桩 " + pileId + " 超过 " + threshold + " 秒未上报心跳");
        assetFacade.coordinatePileTimeout(pileId, checkedAt, "C-OFFLINE-" + alarm.getId());
        return true;
    }

    @Scheduled(fixedDelayString = "${monitoring.scan.recovery-interval-ms:60000}")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int scanRecovery() {
        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        int recovered = 0;
        for (DeviceAlarm candidate : alarmMapper.findRecoveryDue(now)) {
            devices.lock(candidate.getPileId(), candidate.getGunId());
            DeviceAlarm alarm = alarmMapper.findById(candidate.getId());
            if (alarm == null || !"PROCESSING".equals(alarm.getStatus()) || !recovery.isHealthy(alarm, now)) continue;
            if (alarmMapper.markRecovered(alarm.getId(), alarm.getRecoveryCheckStartedAt(), now) > 0) {
                alarmService.writeEvent(alarm.getId(), "RECOVERED", null,
                        "连续正常观察满 " + alarm.getRecoveryCheckMinutes() + " 分钟，告警恢复");
                devices.refresh(alarm, null, "MONITORING-RECOVER-" + alarm.getId());
                recovered++;
            }
        }
        if (recovered > 0) {
            log.info("观察期满恢复 {} 条告警", recovered);
        }
        return recovered;
    }

    private LocalDateTime timedOutBaseline(PileHeartbeat pile, LocalDateTime now, int threshold) {
        if (pile == null || !Boolean.TRUE.equals(pile.getEnabled()) || pile.getRetiredAt() != null
                || pile.getMonitoringStartedAt() == null) {
            return null;
        }
        LocalDateTime started = pile.getMonitoringStartedAt();
        LocalDateTime heartbeat = pile.getLastHeartbeatAt();
        LocalDateTime baseline = heartbeat != null && heartbeat.isAfter(started) ? heartbeat : started;
        return baseline.plusSeconds(threshold).isBefore(now) ? baseline : null;
    }

    private Integer offlineThreshold(AlarmRule rule) {
        Integer threshold = rule == null ? null : rule.getOfflineThresholdSeconds();
        return threshold != null && threshold > 0 ? threshold : null;
    }
}
