package com.evcharging.monitoring.dto;

import jakarta.validation.constraints.NotBlank;

/** POST /api/work-orders/{workOrderId}/repair 请求体。 */
public record RepairRequest(
        @NotBlank(message = "repairResult 不能为空") String repairResult,
        String replacedParts
) {
}