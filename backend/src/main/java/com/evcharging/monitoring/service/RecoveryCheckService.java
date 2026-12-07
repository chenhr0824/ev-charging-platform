package com.evcharging.monitoring.service;

import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.dto.PileHeartbeat;
import com.evcharging.monitoring.mapper.MonitorReadingMapper;
import com.evcharging.monitoring.mapper.PileHeartbeatMapper;
import java.time.Duration;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;

/** 扫描恢复与人工关单共用一套判断：时间到了 + 心跳在线 + 期间有连续正常采集。 */
@Service
public class RecoveryCheckService {
    private static final int MAX_GAP_SECONDS = 120;
    private final MonitorReadingMapper readings;
    private final PileHeartbeatMapper piles;

    public RecoveryCheckService(MonitorReadingMapper readings, PileHeartbeatMapper piles) {
        this.readings = readings;
        this.piles = piles;
    }

    public boolean isHealthy(DeviceAlarm alarm, LocalDateTime now) {
        LocalDateTime start = alarm.getRecoveryCheckStartedAt();
        Integer minutes = alarm.getRecoveryCheckMinutes();
        if (start == null || minutes == null || minutes <= 0
                || now.isBefore(start.plusMinutes(minutes))) return false;
        PileHeartbeat pile = piles.findById(alarm.getPileId());
        if (pile == null || !Boolean.TRUE.equals(pile.getEnabled()) || pile.getRetiredAt() != null
                || pile.getLastHeartbeatAt() == null || pile.getLastHeartbeatAt().isAfter(now)
                || Duration.between(pile.getLastHeartbeatAt(), now).getSeconds() > MAX_GAP_SECONDS) return false;
        // 离线故障由心跳事实验证；其他故障还需对应设备的正常读数，不以“没人上报”当恢复。
        if ("PILE_OFFLINE".equals(alarm.getAlarmCode())) return true;
        var samples = readings.findObservationSamples(alarm.getPileId(), alarm.getGunId(), start, now);
        if (samples.isEmpty()) return false;
        LocalDateTime previous = start;
        for (MonitorReading sample : samples) {
            LocalDateTime at = sample.getCollectedAt();
            if (at == null || at.isBefore(previous) || at.isAfter(now)
                    || Duration.between(previous, at).getSeconds() > MAX_GAP_SECONDS
                    || (sample.getFaultCode() != null && !sample.getFaultCode().isBlank())
                    || (sample.getOfflineDurationS() != null && sample.getOfflineDurationS() > MAX_GAP_SECONDS)) return false;
            previous = at;
        }
        return Duration.between(previous, now).getSeconds() <= MAX_GAP_SECONDS;
    }
}
