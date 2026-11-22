package com.evcharging.monitoring.service;

import com.evcharging.common.TimeSupport;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.AlarmEvent;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.mapper.AlarmEventMapper;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 告警查询与确认响应。恢复与关闭由工单动作驱动。 */
@Service
public class AlarmService {
    private final DeviceAlarmMapper alarmMapper;
    private final AlarmEventMapper eventMapper;

    public AlarmService(DeviceAlarmMapper alarmMapper, AlarmEventMapper eventMapper) {
        this.alarmMapper = alarmMapper;
        this.eventMapper = eventMapper;
    }

    public PageResult<DeviceAlarm> page(Long pileId, Long gunId, Long stationId, String status,
                                        String alarmLevel, LocalDateTime from, LocalDateTime to,
                                        List<Long> operatorIds, int page, int pageSize) {
        checkRange(from, to);
        int p = PageResult.normalizePage(page);
        int size = PageResult.normalizePageSize(pageSize);
        long total = alarmMapper.count(pileId, gunId, stationId, status, alarmLevel, from, to, operatorIds);
        List<DeviceAlarm> items = alarmMapper.findPage(pileId, gunId, stationId, status, alarmLevel,
                from, to, operatorIds, PageResult.offset(p, size), size);
        return PageResult.of(items, total, p, size);
    }

    public DeviceAlarm detail(Long alarmId) {
        DeviceAlarm alarm = alarmMapper.findById(alarmId);
        if (alarm == null) {
            throw MonitoringException.notFound("告警不存在：" + alarmId);
        }
        return alarm;
    }

    public List<DeviceAlarm> activeList(List<Long> operatorIds) {
        return alarmMapper.findActiveList(operatorIds);
    }

    public PageResult<AlarmEvent> events(Long alarmId, int page, int pageSize) {
        if (alarmMapper.findById(alarmId) == null) {
            throw MonitoringException.notFound("告警不存在：" + alarmId);
        }
        int p = PageResult.normalizePage(page);
        int size = PageResult.normalizePageSize(pageSize);
        long total = eventMapper.countByAlarmId(alarmId);
        return PageResult.of(eventMapper.findPage(alarmId, PageResult.offset(p, size), size),
                total, p, size);
    }

    /** 确认响应：仅 OPEN 可确认，写首次响应时间。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DeviceAlarm acknowledge(Long alarmId, Long actorAccountId, String comment) {
        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        if (alarmMapper.acknowledge(alarmId, now) == 0) {
            DeviceAlarm existing = alarmMapper.findById(alarmId);
            if (existing == null) {
                throw MonitoringException.notFound("告警不存在：" + alarmId);
            }
            throw MonitoringException.stateConflict(
                    "只有 OPEN 状态的告警可以确认响应，当前状态：" + existing.getStatus());
        }
        writeEvent(alarmId, "ACKNOWLEDGED", actorAccountId,
                comment == null || comment.isBlank() ? "运维确认响应" : comment);
        return alarmMapper.findById(alarmId);
    }

    /** 供工单派发与扫描任务复用的写事件入口。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void writeEvent(Long alarmId, String eventType, Long actorAccountId, String content) {
        AlarmEvent event = new AlarmEvent();
        event.setAlarmId(alarmId);
        event.setEventType(eventType);
        event.setActorAccountId(actorAccountId);
        event.setEventAt(TimeSupport.toDatabase(Instant.now()));
        event.setContent(content);
        eventMapper.insert(event);
    }

    private void checkRange(LocalDateTime from, LocalDateTime to) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw MonitoringException.invalidTimeRange("from 必须早于 to");
        }
    }
}
