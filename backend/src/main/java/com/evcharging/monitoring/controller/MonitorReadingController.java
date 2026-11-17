package com.evcharging.monitoring.controller;

import com.evcharging.common.ApiResponse;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.dto.ReadingIngestRequest;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.service.MonitorReadingService;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/monitor-readings")
public class MonitorReadingController {
    private final MonitorReadingService readingService;

    public MonitorReadingController(MonitorReadingService readingService) {
        this.readingService = readingService;
    }

    /** 分页查询采集数据，时间区间左闭右开。 */
    @GetMapping
    public ApiResponse<PageResult<MonitorReading>> page(
            @RequestParam(required = false) Long pileId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return new ApiResponse<>("OK", "查询成功",
                readingService.page(pileId, from, to, page, pageSize));
    }

    /** 每根桩的最新采集，供看板展示与离线告警判定。 */
    @GetMapping("/latest")
    public ApiResponse<List<MonitorReading>> latest() {
        return new ApiResponse<>("OK", "查询成功", readingService.latestAll());
    }

    /** 设备上报一条采集数据，重复上报由 (pile_id, gun_key, collected_at) 唯一索引拒绝。 */
    @PostMapping
    public ResponseEntity<ApiResponse<MonitorReading>> ingest(@Valid @RequestBody ReadingIngestRequest request) {
        MonitorReading saved = readingService.ingest(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>("OK", "采集已入库", saved));
    }
}