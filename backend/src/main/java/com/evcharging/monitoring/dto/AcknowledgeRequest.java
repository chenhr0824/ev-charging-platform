package com.evcharging.monitoring.dto;

import jakarta.validation.constraints.NotNull;

/** 确认响应告警的请求体。 */
public record AcknowledgeRequest(
        @NotNull(message = "operatorAccountId 不能为空") Long operatorAccountId,
        String note
) {
}