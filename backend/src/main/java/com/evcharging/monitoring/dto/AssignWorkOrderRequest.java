package com.evcharging.monitoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 派发维修工单的请求体。 */
public record AssignWorkOrderRequest(
        @NotNull(message = "alarmId 不能为空") Long alarmId,
        @NotNull(message = "assigneeAccountId 不能为空") Long assigneeAccountId,
        @NotNull(message = "operatorAccountId 不能为空") Long operatorAccountId,
        @NotBlank(message = "workOrderNo 不能为空") String workOrderNo,
        String note
) {
}