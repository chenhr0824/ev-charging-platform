package com.evcharging.monitoring.dto;

import jakarta.validation.constraints.NotNull;

/** POST /api/alarms/{alarmId}/work-orders 请求体。 */
public record CreateWorkOrderRequest(
        @NotNull(message = "assigneeAccountId 不能为空") Long assigneeAccountId
) {
}