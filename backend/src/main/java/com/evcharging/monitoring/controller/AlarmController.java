package com.evcharging.monitoring.controller;

import com.evcharging.common.TimeSupport;
import com.evcharging.common.ApiResponse;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.evcharging.monitoring.dto.CommentRequest;
import com.evcharging.monitoring.dto.CreateWorkOrderRequest;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.AlarmEvent;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
import com.evcharging.monitoring.service.MonitoringException;
import com.evcharging.monitoring.service.AlarmService;
import com.evcharging.monitoring.service.WorkOrderService;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 身份与权限来自 D 的 IdentityFacade（服务端 Session），不再接受客户端传入的操作人。 */
@RestController
@RequestMapping("/api/alarms")
public class AlarmController {
    private static final String READ = "monitoring:read";
    private static final String MANAGE = "monitoring:manage";

    private final AlarmService alarmService;
    private final WorkOrderService workOrderService;
    private final com.evcharging.monitoring.mapper.MonitoringScopeMapper scopeMapper;
    private final IdentityFacade identityFacade;

    public AlarmController(AlarmService alarmService, WorkOrderService workOrderService,
                           IdentityFacade identityFacade,
                           com.evcharging.monitoring.mapper.MonitoringScopeMapper scopeMapper) {
        this.alarmService = alarmService;
        this.workOrderService = workOrderService;
        this.scopeMapper = scopeMapper;
        this.identityFacade = identityFacade;
    }

    @GetMapping
    public ApiResponse<PageResult<DeviceAlarm>> page(
            @RequestParam(required = false) Long pileId,
            @RequestParam(required = false) Long gunId,
            @RequestParam(required = false) Long stationId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String alarmLevel,
            @RequestParam(required = false) OffsetDateTime from,
            @RequestParam(required = false) OffsetDateTime to,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        CurrentActor actor = require(READ);
        return new ApiResponse<>("OK", "成功",
                alarmService.page(pileId, gunId, stationId, status, alarmLevel,
                          from == null ? null : TimeSupport.toDatabase(from.toInstant()),
                          to == null ? null : TimeSupport.toDatabase(to.toInstant()),
                          operatorScope(actor), page, pageSize));
    }

    @GetMapping("/active")
    public ApiResponse<List<DeviceAlarm>> active() {
        CurrentActor actor = require(READ);
        return new ApiResponse<>("OK", "成功", alarmService.activeList(operatorScope(actor)));
    }

    @GetMapping("/{alarmId}")
    public ApiResponse<DeviceAlarm> detail(@PathVariable Long alarmId) {
        CurrentActor actor = require(READ);
        return new ApiResponse<>("OK", "成功", detailInScope(actor, alarmId));
    }

    @GetMapping("/{alarmId}/events")
    public ApiResponse<PageResult<AlarmEvent>> events(@PathVariable Long alarmId,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "20") int pageSize) {
        CurrentActor actor = require(READ);
        detailInScope(actor, alarmId);
        return new ApiResponse<>("OK", "成功", alarmService.events(alarmId, page, pageSize));
    }

    @PostMapping("/{alarmId}/acknowledge")
    public ApiResponse<DeviceAlarm> acknowledge(@PathVariable Long alarmId,
                                                @RequestBody(required = false) CommentRequest request) {
        CurrentActor actor = require(MANAGE);
        detailInScope(actor, alarmId);
        String comment = request == null ? null : request.comment();
        return new ApiResponse<>("OK", "已确认响应",
                alarmService.acknowledge(alarmId, actor.accountId(), comment));
    }

    /** 派单：同一告警只允许一张活动工单。 */
    @PostMapping("/{alarmId}/work-orders")
    public ResponseEntity<ApiResponse<MaintenanceWorkOrder>> createWorkOrder(
            @PathVariable Long alarmId,
            @Valid @RequestBody CreateWorkOrderRequest request) {
        CurrentActor actor = require(MANAGE);
        detailInScope(actor, alarmId);
        MaintenanceWorkOrder order = workOrderService.assign(alarmId, request.assigneeAccountId(), actor.accountId());
        return ResponseEntity.status(HttpStatus.CREATED).body(new ApiResponse<>("OK", "工单已创建", order));
    }


    /** 按 ID 访问时校验告警归属；不属于当前运营商一律按不存在处理，避免探测。 */
    private DeviceAlarm detailInScope(CurrentActor actor, Long alarmId) {
        DeviceAlarm alarm = alarmService.detail(alarmId);
        if (actor.allOperators()) {
            return alarm;
        }
        Long operatorId = scopeMapper.findStationOperator(alarm.getStationIdSnapshot());
        if (operatorId == null || !actor.operatorIds().contains(operatorId)) {
            throw MonitoringException.notFound("告警不存在：" + alarmId);
        }
        return alarm;
    }
    /** 平台角色返回 null（全量）；运营商账号返回自己的范围，空表示看不到任何数据。 */
    private List<Long> operatorScope(CurrentActor actor) {
        return actor.allOperators() ? null : actor.operatorIds();
    }

    private CurrentActor require(String permission) {
        CurrentActor actor = identityFacade.currentActor();
        identityFacade.requirePermission(actor, permission, null);
        return actor;
    }
}
