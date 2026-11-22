package com.evcharging.monitoring.controller;

import java.util.List;
import com.evcharging.common.ApiResponse;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.evcharging.monitoring.dto.CancelRequest;
import com.evcharging.monitoring.dto.CommentRequest;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.dto.RepairRequest;
import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
import com.evcharging.monitoring.entity.WorkOrderEvent;
import com.evcharging.monitoring.service.MonitoringException;
import com.evcharging.monitoring.service.WorkOrderService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 工单查询与六个维修动作。动作由 WorkOrderService 再校验受派人身份。 */
@RestController
@RequestMapping("/api/work-orders")
public class WorkOrderController {
    private static final String READ = "monitoring:read";
    private static final String MANAGE = "monitoring:manage";

    private final WorkOrderService workOrderService;
    private final IdentityFacade identityFacade;
    private final com.evcharging.monitoring.mapper.MonitoringScopeMapper scopeMapper;

    public WorkOrderController(WorkOrderService workOrderService, IdentityFacade identityFacade,
                                com.evcharging.monitoring.mapper.MonitoringScopeMapper scopeMapper) {
        this.workOrderService = workOrderService;
        this.identityFacade = identityFacade;
        this.scopeMapper = scopeMapper;
    }

    @GetMapping
    public ApiResponse<PageResult<MaintenanceWorkOrder>> page(
            @RequestParam(required = false) Long alarmId,
            @RequestParam(required = false) Long assigneeAccountId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        CurrentActor actor = require(READ);
        return new ApiResponse<>("OK", "成功",
                workOrderService.page(alarmId, assigneeAccountId, status, operatorScope(actor), page, pageSize));
    }

    @GetMapping("/assignees")
    public ApiResponse<?> assignees() {
        require(MANAGE);
        return new ApiResponse<>("OK", "成功", workOrderService.assignees());
    }

    @GetMapping("/{workOrderId}")
    public ApiResponse<MaintenanceWorkOrder> detail(@PathVariable Long workOrderId) {
        CurrentActor actor = require(READ);
        requireInScope(actor, workOrderId);
        return new ApiResponse<>("OK", "成功", workOrderService.detail(workOrderId));
    }

    @GetMapping("/{workOrderId}/events")
    public ApiResponse<PageResult<WorkOrderEvent>> events(@PathVariable Long workOrderId,
                                                          @RequestParam(defaultValue = "1") int page,
                                                          @RequestParam(defaultValue = "20") int pageSize) {
        CurrentActor actor = require(READ);
        requireInScope(actor, workOrderId);
        return new ApiResponse<>("OK", "成功", workOrderService.events(workOrderId, page, pageSize));
    }

    @PostMapping("/{workOrderId}/accept")
    public ApiResponse<MaintenanceWorkOrder> accept(@PathVariable Long workOrderId,
                                                    @RequestBody(required = false) CommentRequest request) {
        CurrentActor actor = require(MANAGE);
        requireInScope(actor, workOrderId);
        String comment = request == null ? null : request.comment();
        return new ApiResponse<>("OK", "已接单",
                workOrderService.accept(workOrderId, actor.accountId(), comment));
    }

    @PostMapping("/{workOrderId}/arrive")
    public ApiResponse<MaintenanceWorkOrder> arrive(@PathVariable Long workOrderId,
                                                    @RequestBody(required = false) CommentRequest request) {
        CurrentActor actor = require(MANAGE);
        requireInScope(actor, workOrderId);
        String comment = request == null ? null : request.comment();
        return new ApiResponse<>("OK", "已到场",
                workOrderService.arrive(workOrderId, actor.accountId(), comment));
    }

    @PostMapping("/{workOrderId}/repair")
    public ApiResponse<MaintenanceWorkOrder> repair(@PathVariable Long workOrderId,
                                                    @Valid @RequestBody RepairRequest request) {
        CurrentActor actor = require(MANAGE);
        requireInScope(actor, workOrderId);
        return new ApiResponse<>("OK", "已记录修复",
                workOrderService.repair(workOrderId, actor.accountId(),
                        request.repairResult(), request.replacedParts()));
    }

    @PostMapping("/{workOrderId}/verify")
    public ApiResponse<MaintenanceWorkOrder> verify(@PathVariable Long workOrderId,
                                                    @RequestBody(required = false) CommentRequest request) {
        CurrentActor actor = require(MANAGE);
        requireInScope(actor, workOrderId);
        String comment = request == null ? null : request.comment();
        return new ApiResponse<>("OK", "复核通过，进入恢复观察",
                workOrderService.verify(workOrderId, actor.accountId(), comment));
    }

    @PostMapping("/{workOrderId}/close")
    public ApiResponse<MaintenanceWorkOrder> close(@PathVariable Long workOrderId,
                                                   @RequestBody(required = false) CommentRequest request) {
        CurrentActor actor = require(MANAGE);
        requireInScope(actor, workOrderId);
        String comment = request == null ? null : request.comment();
        return new ApiResponse<>("OK", "工单与告警已关闭",
                workOrderService.close(workOrderId, actor, comment));
    }

    @PostMapping("/{workOrderId}/cancel")
    public ApiResponse<MaintenanceWorkOrder> cancel(@PathVariable Long workOrderId,
                                                    @Valid @RequestBody CancelRequest request) {
        CurrentActor actor = require(MANAGE);
        requireInScope(actor, workOrderId);
        return new ApiResponse<>("OK", "工单已取消",
                workOrderService.cancel(workOrderId, actor.accountId(), request.reason()));
    }

    /** 平台角色返回 null（全量）；运营商账号返回自己的范围。 */
    private List<Long> operatorScope(CurrentActor actor) {
        return actor.allOperators() ? null : actor.operatorIds();
    }


    /** 按 ID 访问时校验工单归属；不属于当前运营商一律按不存在处理。 */
    private void requireInScope(CurrentActor actor, Long workOrderId) {
        if (actor.allOperators()) {
            return;
        }
        Long stationId = scopeMapper.findWorkOrderStation(workOrderId);
        Long operatorId = stationId == null ? null : scopeMapper.findStationOperator(stationId);
        if (operatorId == null || !actor.operatorIds().contains(operatorId)) {
            throw MonitoringException.notFound("工单不存在：" + workOrderId);
        }
    }
    private CurrentActor require(String permission) {
        CurrentActor actor = identityFacade.currentActor();
        identityFacade.requirePermission(actor, permission, null);
        return actor;
    }
}
