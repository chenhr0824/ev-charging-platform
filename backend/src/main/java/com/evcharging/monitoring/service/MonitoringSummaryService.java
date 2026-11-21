package com.evcharging.monitoring.service;

import com.evcharging.monitoring.dto.MonitoringSummary;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.mapper.MonitoringSummaryMapper;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;

/**
 * 看板汇总。读数按 collectedAt、告警按 occurredAt、工单按 assignedAt 各自筛选，
 * 状态数量取各自集合内的当前状态计数。
 */
@Service
public class MonitoringSummaryService {
    private final MonitoringSummaryMapper summaryMapper;
    private final DeviceAlarmMapper alarmMapper;

    public MonitoringSummaryService(MonitoringSummaryMapper summaryMapper,
                                    DeviceAlarmMapper alarmMapper) {
        this.summaryMapper = summaryMapper;
        this.alarmMapper = alarmMapper;
    }

    public MonitoringSummary build(Long stationId, LocalDateTime from, LocalDateTime to,
                                   java.util.List<Long> operatorIds) {
        if (from == null || to == null) {
            throw MonitoringException.invalid("from 与 to 必填");
        }
        if (!from.isBefore(to)) {
            throw MonitoringException.invalidTimeRange("from 必须早于 to");
        }
        long readingCount = summaryMapper.countReadings(stationId, from, to, operatorIds);
        long alarmCount = alarmMapper.countInRange(stationId, from, to, false, false, operatorIds);
        long openAlarmCount = alarmMapper.countInRange(stationId, from, to, true, false, operatorIds);
        long overdueAlarmCount = alarmMapper.countInRange(stationId, from, to, false, true, operatorIds);
        long closedWorkOrderCount = summaryMapper.countWorkOrders(stationId, from, to, "CLOSED", operatorIds);
        long cancelledWorkOrderCount = summaryMapper.countWorkOrders(stationId, from, to, "CANCELLED", operatorIds);
        long allWorkOrders = summaryMapper.countWorkOrders(stationId, from, to, null, operatorIds);
        long activeWorkOrderCount = allWorkOrders - closedWorkOrderCount - cancelledWorkOrderCount;
        return new MonitoringSummary(readingCount, alarmCount, openAlarmCount,
                overdueAlarmCount, activeWorkOrderCount, closedWorkOrderCount);
    }
}