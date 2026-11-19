package com.evcharging.monitoring.controller;

import com.evcharging.common.ApiResponse;
import com.evcharging.monitoring.service.HeartbeatService;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 心跳接收。路径归 C，但 last_heartbeat_at / monitoring_started_at 是 A 的字段，
 * 待 A 的 AssetFacade 就绪后改为通过 Facade 写入。
 */
@RestController
@RequestMapping("/api/piles")
public class PileHeartbeatController {
    private final HeartbeatService heartbeatService;

    public PileHeartbeatController(HeartbeatService heartbeatService) {
        this.heartbeatService = heartbeatService;
    }

    @PostMapping("/{pileId}/heartbeats")
    public ApiResponse<Map<String, Object>> heartbeat(@PathVariable Long pileId) {
        return new ApiResponse<>("OK", "心跳已接收", heartbeatService.record(pileId));
    }
}