package com.evcharging.monitoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 工单状态流转请求体。status 取值见工单状态机。 */
public record WorkOrderTransitRequest(
        @NotBlank(message = "status 不能为空") String status,
        @NotNull(message = "operatorAccountId 不能为空") Long operatorAccountId,
        String repairResult,
        String replacedParts
) {
}