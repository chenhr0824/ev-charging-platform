package com.evcharging.monitoring.controller;

import com.evcharging.common.TimeSupport;
import com.evcharging.common.ApiResponse;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.dto.ReadingIngestRequest;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.service.MonitorReadingService;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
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
    private static final String READ = "monitoring:read";
    private static final String MANAGE = "monitoring:manage";

    private final MonitorReadingService readingService;
    private final IdentityFacade identityFacade;
    private final com.evcharging.monitoring.mapper.MonitoringScopeMapper scope;

    public MonitorReadingController(MonitorReadingService readingService,
                                    IdentityFacade identityFacade, com.evcharging.monitoring.mapper.MonitoringScopeMapper scope) {
        this.scope = scope;
        this.readingService = readingService;
        this.identityFacade = identityFacade;
    }

    @GetMapping
    public ApiResponse<PageResult<MonitorReading>> page(
            @RequestParam Long pileId,
            @RequestParam(required = false) Long gunId,
            @RequestParam OffsetDateTime from,
            @RequestParam OffsetDateTime to,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        CurrentActor actor = require(READ);
        return new ApiResponse<>("OK", "成功", readingService.page(pileId, gunId,
                    TimeSupport.toDatabase(from.toInstant()),
                    TimeSupport.toDatabase(to.toInstant()), operatorScope(actor), page, pageSize));
    }

    @GetMapping("/latest")
    public ApiResponse<List<MonitorReading>> latest() {
        CurrentActor actor = require(READ);
        return new ApiResponse<>("OK", "成功", readingService.latestAll(operatorScope(actor)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<MonitorReading>> ingest(@Valid @RequestBody ReadingIngestRequest request) {
        CurrentActor actor = require(MANAGE);
        Long operator = scope.findPileOperator(request.pileId());
        if (operator == null) throw com.evcharging.common.BusinessException.notFound("充电桩不存在");
        identityFacade.requirePermission(actor, MANAGE, operator);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>("OK", "采集已入库", readingService.ingest(request, actor)));
    }

    /** 平台角色返回 null（全量）；运营商账号返回自己的范围。 */

    private List<Long> operatorScope(CurrentActor actor) {

        return actor.allOperators() ? null : actor.operatorIds();

    }


    private CurrentActor require(String permission) {
        CurrentActor actor = identityFacade.currentActor();
        identityFacade.requirePermission(actor, permission, null);
        return actor;
    }
}
