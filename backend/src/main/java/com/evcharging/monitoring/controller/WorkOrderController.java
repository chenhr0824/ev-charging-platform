package com.evcharging.monitoring.controller;

import com.evcharging.common.ApiResponse;
import com.evcharging.monitoring.dto.AssignWorkOrderRequest;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.dto.WorkOrderTransitRequest;
import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
import com.evcharging.monitoring.entity.WorkOrderEvent;
import com.evcharging.monitoring.service.WorkOrderService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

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
            @RequestParam(required = false) Long assigneeId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return new ApiResponse<>("OK", "查询成功",
                workOrderService.page(alarmId, assigneeId, status, page, pageSize));
    }

    /** 派单：创建工单，同一告警同时只允许一张活动工单。 */
    @PostMapping
    public ResponseEntity<ApiResponse<MaintenanceWorkOrder>> assign(
            @Valid @RequestBody AssignWorkOrderRequest request) {
        MaintenanceWorkOrder order = workOrderService.assign(request.alarmId(),
                request.assigneeAccountId(), request.operatorAccountId(),
                request.workOrderNo(), request.note());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>("OK", "工单已创建", order));
    }

    /** 工单状态流转：ASSIGNED → ACCEPTED → ARRIVED → REPAIRED → VERIFIED → CLOSED。 */
    @PatchMapping("/{id}/status")
    public ApiResponse<MaintenanceWorkOrder> transit(@PathVariable Long id,
                                                     @Valid @RequestBody WorkOrderTransitRequest request) {
        return new ApiResponse<>("OK", "状态已更新",
                workOrderService.transit(id, request.status(), request.operatorAccountId(),
                        request.repairResult(), request.replacedParts()));
    }

    @GetMapping("/{id}/events")
    public ApiResponse<List<WorkOrderEvent>> events(@PathVariable Long id) {
        return new ApiResponse<>("OK", "查询成功", workOrderService.events(id));
    }
}