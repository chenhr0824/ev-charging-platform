package com.evcharging.monitoring.controller;

import com.evcharging.common.ApiResponse;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.dto.ReadingIngestRequest;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.service.MonitorReadingService;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 采集写入与查询。带 faultCode 的读数会按规则生成告警。 */
@RestController
@RequestMapping("/api/monitor-readings")
public class MonitorReadingController {
    private final MonitorReadingService readingService;

    public MonitorReadingController(MonitorReadingService readingService) {
        this.readingService = readingService;
    }

    @GetMapping
    public ApiResponse<PageResult<MonitorReading>> page(
            @RequestParam(required = false) Long pileId,
            @RequestParam(required = false) Long gunId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return new ApiResponse<>("OK", "成功", readingService.page(pileId, gunId, from, to, page, pageSize));
    }

    @GetMapping("/latest")
    public ApiResponse<List<MonitorReading>> latest() {
        return new ApiResponse<>("OK", "成功", readingService.latestAll());
    }

    @PostMapping
    public ResponseEntity<ApiResponse<MonitorReading>> ingest(@Valid @RequestBody ReadingIngestRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>("OK", "采集已入库", readingService.ingest(request)));
    }
}