package com.evcharging.monitoring.service;

import com.evcharging.monitoring.dto.DeviceAlarmDetail;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.AlarmEvent;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.mapper.AlarmEventMapper;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.mapper.MaintenanceWorkOrderMapper;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 告警查询、确认响应与恢复。 */
@Service
public class AlarmService {
    private final DeviceAlarmMapper alarmMapper;
    private final AlarmEventMapper eventMapper;
    private final MaintenanceWorkOrderMapper workOrderMapper;

    public AlarmService(DeviceAlarmMapper alarmMapper,
                        AlarmEventMapper eventMapper,
                        MaintenanceWorkOrderMapper workOrderMapper) {
        this.alarmMapper = alarmMapper;
        this.eventMapper = eventMapper;
        this.workOrderMapper = workOrderMapper;
    }

    public PageResult<DeviceAlarm> page(Long pileId, Long stationId, String status,
                                        String alarmLevel, int page, int pageSize) {
        int p = PageResult.normalizePage(page);
        int size = PageResult.normalizePageSize(pageSize);
        long total = alarmMapper.count(pileId, stationId, status, alarmLevel);
        List<DeviceAlarm> items = alarmMapper.findPage(pileId, stationId, status, alarmLevel,
                PageResult.offset(p, size), size);
        return PageResult.of(items, total, p, size);
    }

    public DeviceAlarmDetail detail(Long alarmId) {
        DeviceAlarm alarm = alarmMapper.findById(alarmId);
        if (alarm == null) {
            throw MonitoringException.notFound("告警不存在：" + alarmId);
        }
        return new DeviceAlarmDetail(
                alarm,
                eventMapper.findByAlarmId(alarmId),
                workOrderMapper.findByAlarmId(alarmId));
    }

    public List<DeviceAlarm> activeList() {
        return alarmMapper.findActiveList();
    }

    /** 确认响应：仅 OPEN 可确认，写首次响应时间并追加事件。 */
    @Transactional
    public DeviceAlarm acknowledge(Long alarmId, Long operatorAccountId, String note) {
        LocalDateTime now = LocalDateTime.now();
        int updated = alarmMapper.acknowledge(alarmId, now);
        if (updated == 0) {
            DeviceAlarm existing = alarmMapper.findById(alarmId);
            if (existing == null) {
                throw MonitoringException.notFound("告警不存在：" + alarmId);
            }
            throw MonitoringException.conflict("ALARM_NOT_OPEN",
                    "只有 OPEN 状态的告警可以确认响应，当前状态：" + existing.getStatus());
        }
        eventMapper.insert(buildEvent(alarmId, "ACKNOWLEDGED", operatorAccountId,
                note == null ? "运维确认响应" : note));
        return alarmMapper.findById(alarmId);
    }

    /**
     * 置为 RECOVERED。观察期由数据库字段 recovery_check_minutes 表达，
     * 定时任务在观察期满后调用同一方法。
     */
    @Transactional
    public DeviceAlarm recover(Long alarmId, Long operatorAccountId, String note) {
        DeviceAlarm alarm = alarmMapper.findById(alarmId);
        if (alarm == null) {
            throw MonitoringException.notFound("告警不存在：" + alarmId);
        }
        LocalDateTime now = LocalDateTime.now();
        int updated = alarmMapper.markRecovered(alarmId, now, now);
        if (updated == 0) {
            throw MonitoringException.conflict("ALARM_NOT_PROCESSING",
                    "只有 PROCESSING 或 ACKNOWLEDGED 的告警可以置为已恢复，当前状态：" + alarm.getStatus());
        }
        eventMapper.insert(buildEvent(alarmId, "RECOVERED", operatorAccountId,
                note == null ? "连续正常观察通过，告警恢复" : note));
        return alarmMapper.findById(alarmId);
    }

    /** 复核对账后将 RECOVERED 关闭。 */
    @Transactional
    public DeviceAlarm close(Long alarmId, Long operatorAccountId, String note) {
        DeviceAlarm alarm = alarmMapper.findById(alarmId);
        if (alarm == null) {
            throw MonitoringException.notFound("告警不存在：" + alarmId);
        }
        int updated = alarmMapper.close(alarmId, LocalDateTime.now());
        if (updated == 0) {
            throw MonitoringException.conflict("ALARM_NOT_RECOVERED",
                    "只有 RECOVERED 的告警可以关闭，当前状态：" + alarm.getStatus());
        }
        eventMapper.insert(buildEvent(alarmId, "CLOSED", operatorAccountId,
                note == null ? "复核完成，告警关闭" : note));
        return alarmMapper.findById(alarmId);
    }

    private AlarmEvent buildEvent(Long alarmId, String type, Long actor, String content) {
        AlarmEvent event = new AlarmEvent();
        event.setAlarmId(alarmId);
        event.setEventType(type);
        event.setActorAccountId(actor);
        event.setEventAt(LocalDateTime.now());
        event.setContent(content);
        return event;
    }
}