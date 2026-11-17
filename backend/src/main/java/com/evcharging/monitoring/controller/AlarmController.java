package com.evcharging.monitoring.controller;

import com.evcharging.common.ApiResponse;
import com.evcharging.monitoring.dto.AcknowledgeRequest;
import com.evcharging.monitoring.dto.DeviceAlarmDetail;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.service.AlarmService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/alarms")
public class AlarmController {
    private final AlarmService alarmService;

    public AlarmController(AlarmService alarmService) {
        this.alarmService = alarmService;
    }

    /** 分页查询告警，支持按桩、场站快照、状态、等级过滤。 */
    @GetMapping
    public ApiResponse<PageResult<DeviceAlarm>> page(
            @RequestParam(required = false) Long pileId,
            @RequestParam(required = false) Long stationId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String alarmLevel,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return new ApiResponse<>("OK", "查询成功",
                alarmService.page(pileId, stationId, status, alarmLevel, page, pageSize));
    }

    /** 未关闭的活动告警，供值班台轮询。 */
    @GetMapping("/active")
    public ApiResponse<List<DeviceAlarm>> active() {
        return new ApiResponse<>("OK", "查询成功", alarmService.activeList());
    }

    @GetMapping("/{id}")
    public ApiResponse<DeviceAlarmDetail> detail(@PathVariable Long id) {
        return new ApiResponse<>("OK", "查询成功", alarmService.detail(id));
    }

    /** 确认响应，告警由 OPEN 变为 ACKNOWLEDGED。 */
    @PostMapping("/{id}/acknowledge")
    public ResponseEntity<ApiResponse<DeviceAlarm>> acknowledge(@PathVariable Long id,
                                                                @Valid @RequestBody AcknowledgeRequest request) {
        DeviceAlarm alarm = alarmService.acknowledge(id, request.operatorAccountId(), request.note());
        return ResponseEntity.status(HttpStatus.OK)
                .body(new ApiResponse<>("OK", "已确认响应", alarm));
    }

    @PostMapping("/{id}/recover")
    public ApiResponse<DeviceAlarm> recover(@PathVariable Long id,
                                            @Valid @RequestBody AcknowledgeRequest request) {
        return new ApiResponse<>("OK", "已置为恢复",
                alarmService.recover(id, request.operatorAccountId(), request.note()));
    }

    @PostMapping("/{id}/close")
    public ApiResponse<DeviceAlarm> close(@PathVariable Long id,
                                          @Valid @RequestBody AcknowledgeRequest request) {
        return new ApiResponse<>("OK", "已关闭",
                alarmService.close(id, request.operatorAccountId(), request.note()));
    }
}