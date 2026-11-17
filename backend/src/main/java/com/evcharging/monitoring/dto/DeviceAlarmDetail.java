package com.evcharging.monitoring.dto;

import com.evcharging.monitoring.entity.AlarmEvent;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
import java.util.List;

/** 告警详情：本体 + 事件时间线 + 关联工单。 */
public record DeviceAlarmDetail(
        DeviceAlarm alarm,
        List<AlarmEvent> events,
        List<MaintenanceWorkOrder> workOrders
) {
}