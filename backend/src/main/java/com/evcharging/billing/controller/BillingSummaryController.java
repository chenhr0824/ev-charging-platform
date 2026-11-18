package com.evcharging.billing.controller;

import com.evcharging.billing.dto.BillingViews;
import com.evcharging.billing.service.BillingSummaryService;
import com.evcharging.common.ApiResponse;
import com.evcharging.security.CurrentActor;
import java.time.OffsetDateTime;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BillingSummaryController {
    private final BillingSummaryService summaryService;

    public BillingSummaryController(BillingSummaryService summaryService) {
        this.summaryService = summaryService;
    }

    @GetMapping("/api/billing/summary")
    public ApiResponse<BillingViews.Summary> summary(
            @AuthenticationPrincipal CurrentActor actor,
            @RequestParam(required = false) Long stationId,
            @RequestParam(required = false) OffsetDateTime from,
            @RequestParam(required = false) OffsetDateTime to) {
        return new ApiResponse<>("OK", "成功",
                summaryService.summary(actor, stationId, from, to));
    }
}
