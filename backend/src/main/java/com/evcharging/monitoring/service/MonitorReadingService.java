package com.evcharging.monitoring.service;

import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.dto.PileHeartbeat;
import com.evcharging.monitoring.dto.ReadingIngestRequest;
import com.evcharging.monitoring.entity.AlarmRule;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.mapper.AlarmRuleMapper;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.mapper.MonitorReadingMapper;
import com.evcharging.monitoring.mapper.PileHeartbeatMapper;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 采集写入与查询。按规范 5 节，带 faultCode 的读数匹配启用的 alarm_rule.alarmCode；
 * 未知非空码返回 VALIDATION_ERROR；同一设备同一故障只保留一条活动告警。
 */
@Service
public class MonitorReadingService {
    private final MonitorReadingMapper readingMapper;
    private final AlarmRuleMapper ruleMapper;
    private final DeviceAlarmMapper alarmMapper;
    private final PileHeartbeatMapper pileMapper;
    private final AlarmService alarmService;

    public MonitorReadingService(MonitorReadingMapper readingMapper,
                                 AlarmRuleMapper ruleMapper,
                                 DeviceAlarmMapper alarmMapper,
                                 PileHeartbeatMapper pileMapper,
                                 AlarmService alarmService) {
        this.readingMapper = readingMapper;
        this.ruleMapper = ruleMapper;
        this.alarmMapper = alarmMapper;
        this.pileMapper = pileMapper;
        this.alarmService = alarmService;
    }

    @Transactional
    public MonitorReading ingest(ReadingIngestRequest request) {
        if (request.outputVoltageV() == null && request.outputCurrentA() == null
                && request.powerKw() == null && request.moduleTempC() == null
                && request.offlineDurationS() == null && request.faultCode() == null) {
            throw MonitoringException.invalid("采集记录至少要包含一项测量值或故障码");
        }
        PileHeartbeat pile = pileMapper.findById(request.pileId());
        if (pile == null) {
            throw MonitoringException.notFound("充电桩不存在：" + request.pileId());
        }
        if (request.gunId() != null) {
            verifyGunBelongsToPile(request.pileId(), request.gunId());
        }

        AlarmRule rule = null;
        if (request.faultCode() != null && !request.faultCode().isBlank()) {
            rule = ruleMapper.findByCode(request.faultCode());
            if (rule == null || !Boolean.TRUE.equals(rule.getEnabled())) {
                throw MonitoringException.invalid("未知或已停用的故障码：" + request.faultCode());
            }
        }

        MonitorReading reading = new MonitorReading();
        reading.setPileId(request.pileId());
        reading.setGunId(request.gunId());
        reading.setCollectedAt(request.collectedAt() == null ? LocalDateTime.now() : request.collectedAt());
        reading.setOutputVoltageV(request.outputVoltageV());
        reading.setOutputCurrentA(request.outputCurrentA());
        reading.setPowerKw(request.powerKw());
        reading.setModuleTempC(request.moduleTempC());
        reading.setOfflineDurationS(request.offlineDurationS());
        reading.setFaultCode(request.faultCode());
        try {
            readingMapper.insert(reading);
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            // 唯一键 (pile_id, gun_key, collected_at)：同键同内容返回原记录，不同内容报冲突
            MonitorReading existing = readingMapper.findBySampleKey(
                    reading.getPileId(), reading.getGunId(), reading.getCollectedAt());
            if (existing != null && sameSample(existing, reading)) {
                return existing;
            }
            throw MonitoringException.stateConflict("READING_CONFLICT",
                    "相同采集时刻已存在内容不同的记录：桩 " + reading.getPileId()
                            + " 于 " + reading.getCollectedAt());
        }

        if (rule != null) {
            raiseOrExtendAlarm(pile, request.gunId(), rule, reading.getCollectedAt());
        }
        return reading;
    }

    /**
     * 无活动告警则建单；已有活动告警则不重复建单，
     * 若正在恢复观察则重置观察起点（观察中再次异常需重计时）。
     */
    private void raiseOrExtendAlarm(PileHeartbeat pile, Long gunId, AlarmRule rule, LocalDateTime occurredAt) {
        DeviceAlarm existing = alarmMapper.findActiveByKey(pile.getPileId(), gunId, rule.getAlarmCode());
        if (existing != null) {
            if (existing.getRecoveryCheckStartedAt() != null) {
                alarmMapper.resetRecoveryCheck(existing.getId());
                alarmService.writeEvent(existing.getId(), "RECOVERY_CHECK_RESET", null,
                        "恢复观察期间再次上报故障，观察计时重新开始");
            }
            return;
        }
        DeviceAlarm alarm = new DeviceAlarm();
        alarm.setAlarmCode(rule.getAlarmCode());
        alarm.setRuleId(rule.getId());
        alarm.setStationIdSnapshot(pile.getStationId());
        alarm.setPileId(pile.getPileId());
        alarm.setGunId(gunId);
        alarm.setAlarmLevel(rule.getAlarmLevel());
        alarm.setOccurredAt(occurredAt);
        alarm.setResponseDeadline(occurredAt.plusMinutes(rule.getResponseMinutes()));
        alarm.setRecoveryCheckMinutes(rule.getRecoveryCheckMinutes());
        alarm.setStatus("OPEN");
        alarm.setEscalationLevel(0);
        alarmMapper.insert(alarm);
        alarmService.writeEvent(alarm.getId(), "CREATED", null,
                "采集上报故障码 " + rule.getAlarmCode() + "（桩 " + pile.getPileId()
                        + (gunId == null ? "" : "，枪 " + gunId) + "）");
    }

    private boolean sameSample(MonitorReading a, MonitorReading b) {
        return java.util.Objects.equals(a.getOutputVoltageV(), b.getOutputVoltageV())
                && java.util.Objects.equals(a.getOutputCurrentA(), b.getOutputCurrentA())
                && java.util.Objects.equals(a.getPowerKw(), b.getPowerKw())
                && java.util.Objects.equals(a.getModuleTempC(), b.getModuleTempC())
                && java.util.Objects.equals(a.getOfflineDurationS(), b.getOfflineDurationS())
                && java.util.Objects.equals(a.getFaultCode(), b.getFaultCode());
    }

    private void verifyGunBelongsToPile(Long pileId, Long gunId) {
        PileHeartbeat pile = pileMapper.findById(pileId);
        if (pile == null) {
            throw MonitoringException.notFound("充电桩不存在：" + pileId);
        }
        if (pileMapper.countGunOfPile(pileId, gunId) == 0) {
            throw MonitoringException.invalid("枪 " + gunId + " 不属于桩 " + pileId);
        }
    }

    public PageResult<MonitorReading> page(Long pileId, Long gunId, LocalDateTime from, LocalDateTime to,
                                           int page, int pageSize) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw MonitoringException.invalidTimeRange("from 必须早于 to");
        }
        int p = PageResult.normalizePage(page);
        int size = PageResult.normalizePageSize(pageSize);
        long total = readingMapper.count(pileId, gunId, from, to);
        return PageResult.of(readingMapper.findPage(pileId, gunId, from, to,
                PageResult.offset(p, size), size), total, p, size);
    }

    public List<MonitorReading> latestAll() {
        return readingMapper.findPileLatestAll();
    }

    public LocalDateTime lastCollectedAt(Long pileId) {
        return readingMapper.findLastCollectedAt(pileId);
    }
}