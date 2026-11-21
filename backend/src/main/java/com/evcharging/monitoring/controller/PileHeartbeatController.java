package com.evcharging.monitoring.controller;

import com.evcharging.common.ApiResponse;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.evcharging.monitoring.service.HeartbeatService;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 心跳接收。路径归 C，last_heartbeat_at / monitoring_started_at 是 A 的字段，
 * 实际写入通过 A 的 AssetFacade.recordHeartbeat。
 */
@RestController
@RequestMapping("/api/piles")
public class PileHeartbeatController {
    private static final String MANAGE = "monitoring:manage";

    private final com.evcharging.monitoring.mapper.MonitoringScopeMapper scope;
    private final HeartbeatService heartbeatService;
    private final IdentityFacade identityFacade;

    public PileHeartbeatController(HeartbeatService heartbeatService, IdentityFacade identityFacade,
                                   com.evcharging.monitoring.mapper.MonitoringScopeMapper scope) {
        this.scope = scope;
        this.heartbeatService = heartbeatService;
        this.identityFacade = identityFacade;
    }

    @PostMapping("/{pileId}/heartbeats")
    public ApiResponse<Map<String, Object>> heartbeat(@PathVariable Long pileId) {
        CurrentActor actor = identityFacade.currentActor();
        Long operatorId = scope.findPileOperator(pileId);
        if (operatorId == null) throw com.evcharging.common.BusinessException.notFound("充电桩不存在");
        identityFacade.requirePermission(actor, MANAGE, operatorId);
        return new ApiResponse<>("OK", "心跳已接收", heartbeatService.record(pileId));
    }
}