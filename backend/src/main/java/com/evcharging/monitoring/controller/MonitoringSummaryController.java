package com.evcharging.monitoring.controller;

import com.evcharging.common.ApiResponse;
import com.evcharging.common.TimeSupport;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.evcharging.monitoring.dto.MonitoringSummary;
import com.evcharging.monitoring.service.MonitoringSummaryService;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 看板汇总。身份与权限来自 IdentityFacade，运营商范围按当前账号收敛。 */
@RestController
@RequestMapping("/api/monitoring")
public class MonitoringSummaryController {
    private static final String READ = "monitoring:read";

    private final MonitoringSummaryService summaryService;
    private final IdentityFacade identityFacade;

    public MonitoringSummaryController(MonitoringSummaryService summaryService,
                                       IdentityFacade identityFacade) {
        this.summaryService = summaryService;
        this.identityFacade = identityFacade;
    }

    @GetMapping("/summary")
    public ApiResponse<MonitoringSummary> summary(
            @RequestParam(required = false) Long stationId,
            @RequestParam OffsetDateTime from,
            @RequestParam OffsetDateTime to) {
        CurrentActor actor = identityFacade.currentActor();
        identityFacade.requirePermission(actor, READ, null);
        return new ApiResponse<>("OK", "成功",
                summaryService.build(stationId,
                        TimeSupport.toDatabase(from.toInstant()),
                        TimeSupport.toDatabase(to.toInstant()),
                        operatorScope(actor)));
    }

    /** 平台角色返回 null（全量）；运营商账号返回自己的范围。 */
    private List<Long> operatorScope(CurrentActor actor) {
        return actor.allOperators() ? null : actor.operatorIds();
    }
}
