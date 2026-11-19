package com.evcharging.monitoring.controller;

import com.evcharging.common.ApiResponse;
import com.evcharging.monitoring.dto.CancelRequest;
import com.evcharging.monitoring.dto.CommentRequest;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.dto.RepairRequest;
import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
import com.evcharging.monitoring.entity.WorkOrderEvent;
import com.evcharging.monitoring.service.WorkOrderService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 工单查询与六个维修动作。动作仅受派人或 ADMIN 可执行。 */
@RestController
@RequestMapping("/api/work-orders")
public class WorkOrderController {
    private final WorkOrderService workOrderService;

    public WorkOrderController(WorkOrderService workOrderService) {
        this.workOrderService = workOrderService;
    }

    @GetMapping
    public ApiResponse<PageResult<MaintenanceWorkOrder>> page(
            @RequestParam(required = false) Long alarmId,
            @RequestParam(required = false) Long assigneeAccountId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return new ApiResponse<>("OK", "成功",
                workOrderService.page(alarmId, assigneeAccountId, status, page, pageSize));
    }

    @GetMapping("/{workOrderId}")
    public ApiResponse<MaintenanceWorkOrder> detail(@PathVariable Long workOrderId) {
        return new ApiResponse<>("OK", "成功", workOrderService.detail(workOrderId));
    }

    @GetMapping("/{workOrderId}/events")
    public ApiResponse<PageResult<WorkOrderEvent>> events(@PathVariable Long workOrderId,
                                                          @RequestParam(defaultValue = "1") int page,
                                                          @RequestParam(defaultValue = "20") int pageSize) {
        return new ApiResponse<>("OK", "成功", workOrderService.events(workOrderId, page, pageSize));
    }

    @PostMapping("/{workOrderId}/accept")
    public ApiResponse<MaintenanceWorkOrder> accept(
            @PathVariable Long workOrderId,
            @RequestBody(required = false) CommentRequest request,
            @RequestHeader(value = "X-Actor-Account-Id", required = false) Long actorAccountId) {
        String comment = request == null ? null : request.comment();
        return new ApiResponse<>("OK", "已接单", workOrderService.accept(workOrderId, actorAccountId, comment));
    }

    @PostMapping("/{workOrderId}/arrive")
    public ApiResponse<MaintenanceWorkOrder> arrive(
            @PathVariable Long workOrderId,
            @RequestBody(required = false) CommentRequest request,
            @RequestHeader(value = "X-Actor-Account-Id", required = false) Long actorAccountId) {
        String comment = request == null ? null : request.comment();
        return new ApiResponse<>("OK", "已到场", workOrderService.arrive(workOrderId, actorAccountId, comment));
    }

    @PostMapping("/{workOrderId}/repair")
    public ApiResponse<MaintenanceWorkOrder> repair(
            @PathVariable Long workOrderId,
            @Valid @RequestBody RepairRequest request,
            @RequestHeader(value = "X-Actor-Account-Id", required = false) Long actorAccountId) {
        return new ApiResponse<>("OK", "已记录修复",
                workOrderService.repair(workOrderId, actorAccountId,
                        request.repairResult(), request.replacedParts()));
    }

    @PostMapping("/{workOrderId}/verify")
    public ApiResponse<MaintenanceWorkOrder> verify(
            @PathVariable Long workOrderId,
            @RequestBody(required = false) CommentRequest request,
            @RequestHeader(value = "X-Actor-Account-Id", required = false) Long actorAccountId) {
        String comment = request == null ? null : request.comment();
        return new ApiResponse<>("OK", "复核通过，进入恢复观察",
                workOrderService.verify(workOrderId, actorAccountId, comment));
    }

    @PostMapping("/{workOrderId}/close")
    public ApiResponse<MaintenanceWorkOrder> close(
            @PathVariable Long workOrderId,
            @RequestBody(required = false) CommentRequest request,
            @RequestHeader(value = "X-Actor-Account-Id", required = false) Long actorAccountId) {
        String comment = request == null ? null : request.comment();
        return new ApiResponse<>("OK", "工单与告警已关闭",
                workOrderService.close(workOrderId, actorAccountId, comment));
    }

    @PostMapping("/{workOrderId}/cancel")
    public ApiResponse<MaintenanceWorkOrder> cancel(
            @PathVariable Long workOrderId,
            @Valid @RequestBody CancelRequest request,
            @RequestHeader(value = "X-Actor-Account-Id", required = false) Long actorAccountId) {
        return new ApiResponse<>("OK", "工单已取消",
                workOrderService.cancel(workOrderId, actorAccountId, request.reason()));
    }
}