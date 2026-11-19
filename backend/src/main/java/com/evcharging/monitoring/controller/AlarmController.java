package com.evcharging.monitoring.controller;

import com.evcharging.common.ApiResponse;
import com.evcharging.monitoring.dto.CommentRequest;
import com.evcharging.monitoring.dto.CreateWorkOrderRequest;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.AlarmEvent;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
import com.evcharging.monitoring.service.AlarmService;
import com.evcharging.monitoring.service.WorkOrderService;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 操作人身份暂从 X-Actor-Account-Id 头读取，待 D 的 IdentityFacade 就绪后改为取 Session，
 * 前端传入的值不能授予身份。
 */
@RestController
@RequestMapping("/api/alarms")
public class AlarmController {
    private final AlarmService alarmService;
    private final WorkOrderService workOrderService;

    public AlarmController(AlarmService alarmService, WorkOrderService workOrderService) {
        this.alarmService = alarmService;
        this.workOrderService = workOrderService;
    }

    @GetMapping
    public ApiResponse<PageResult<DeviceAlarm>> page(
            @RequestParam(required = false) Long pileId,
            @RequestParam(required = false) Long gunId,
            @RequestParam(required = false) Long stationId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String alarmLevel,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return new ApiResponse<>("OK", "成功",
                alarmService.page(pileId, gunId, stationId, status, alarmLevel, from, to, page, pageSize));
    }

    @GetMapping("/active")
    public ApiResponse<List<DeviceAlarm>> active() {
        return new ApiResponse<>("OK", "成功", alarmService.activeList());
    }

    @GetMapping("/{alarmId}")
    public ApiResponse<DeviceAlarm> detail(@PathVariable Long alarmId) {
        return new ApiResponse<>("OK", "成功", alarmService.detail(alarmId));
    }

    @GetMapping("/{alarmId}/events")
    public ApiResponse<PageResult<AlarmEvent>> events(@PathVariable Long alarmId,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "20") int pageSize) {
        return new ApiResponse<>("OK", "成功", alarmService.events(alarmId, page, pageSize));
    }

    @PostMapping("/{alarmId}/acknowledge")
    public ApiResponse<DeviceAlarm> acknowledge(
            @PathVariable Long alarmId,
            @RequestBody(required = false) CommentRequest request,
            @RequestHeader(value = "X-Actor-Account-Id", required = false) Long actorAccountId) {
        String comment = request == null ? null : request.comment();
        return new ApiResponse<>("OK", "已确认响应", alarmService.acknowledge(alarmId, actorAccountId, comment));
    }

    /** 派单：同一告警只允许一张活动工单。 */
    @PostMapping("/{alarmId}/work-orders")
    public ResponseEntity<ApiResponse<MaintenanceWorkOrder>> createWorkOrder(
            @PathVariable Long alarmId,
            @Valid @RequestBody CreateWorkOrderRequest request,
            @RequestHeader(value = "X-Actor-Account-Id", required = false) Long actorAccountId) {
        MaintenanceWorkOrder order = workOrderService.assign(alarmId, request.assigneeAccountId(), actorAccountId);
        return ResponseEntity.status(HttpStatus.CREATED).body(new ApiResponse<>("OK", "工单已创建", order));
    }
}