package com.evcharging.billing.controller;

import com.evcharging.billing.dto.BillingRequests;
import com.evcharging.billing.dto.BillingViews;
import com.evcharging.billing.service.ChargingRuleService;
import com.evcharging.common.ApiResponse;
import com.evcharging.common.PageResult;
import com.evcharging.security.CurrentActor;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChargingRuleController {
    private final ChargingRuleService ruleService;

    public ChargingRuleController(ChargingRuleService ruleService) {
        this.ruleService = ruleService;
    }

    @GetMapping("/api/charging-time-periods")
    public ApiResponse<List<BillingViews.TimePeriod>> timePeriods() {
        return new ApiResponse<>("OK", "成功", ruleService.timePeriods());
    }

    @GetMapping("/api/charging-rules")
    public ApiResponse<PageResult<BillingViews.ChargingRule>> list(
            @AuthenticationPrincipal CurrentActor actor,
            @RequestParam(required = false) Long stationId,
            @RequestParam(required = false) String timeType,
            @RequestParam(required = false) OffsetDateTime effectiveAt,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        return new ApiResponse<>("OK", "成功",
                ruleService.list(actor, stationId, timeType, effectiveAt, page, pageSize));
    }

    @PostMapping("/api/charging-rules")
    public ResponseEntity<ApiResponse<BillingViews.ChargingRule>> create(
            @AuthenticationPrincipal CurrentActor actor,
            @Valid @RequestBody BillingRequests.CreateRule request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>("OK", "规则已创建", ruleService.create(actor, request)));
    }
}
