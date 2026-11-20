package com.evcharging.monitoring.dto;

/** GET /api/monitoring/summary 的返回体。 */
public record MonitoringSummary(
        long readingCount,
        long alarmCount,
        long openAlarmCount,
        long overdueAlarmCount,
        long activeWorkOrderCount,
        long closedWorkOrderCount
) {
}