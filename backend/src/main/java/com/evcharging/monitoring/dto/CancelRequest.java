package com.evcharging.monitoring.dto;

import jakarta.validation.constraints.NotBlank;

/** POST /api/work-orders/{workOrderId}/cancel 请求体。 */
public record CancelRequest(
        @NotBlank(message = "reason 不能为空") String reason
) {
}