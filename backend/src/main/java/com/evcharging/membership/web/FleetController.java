package com.evcharging.membership.web;

import com.evcharging.common.ApiResponse;
import com.evcharging.common.BusinessException;
import com.evcharging.common.PageResult;
import com.evcharging.membership.dto.FleetUsage;
import com.evcharging.membership.dto.FleetBill;
import com.evcharging.membership.dto.FleetView;
import com.evcharging.membership.dto.MemberProfile;
import com.evcharging.membership.service.FleetService;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;

@RestController
@RequestMapping("/api/fleets/{fleetId}")
public class FleetController {
    private final IdentityFacade identity;
    private final FleetService service;

    public FleetController(IdentityFacade identity, FleetService service) {
        this.identity = identity;
        this.service = service;
    }

    @GetMapping
    ApiResponse<FleetView> fleet(@PathVariable Long fleetId, @RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query);
        return ok(service.get(identity.currentActor(), MembershipWeb.positiveId(fleetId, "fleetId")));
    }

    @GetMapping("/members")
    ApiResponse<PageResult<MemberProfile>> members(@PathVariable Long fleetId,
                                                   @RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "page", "pageSize");
        var page = MembershipWeb.page(query);
        return ok(service.members(identity.currentActor(), MembershipWeb.positiveId(fleetId, "fleetId"),
                page.page(), page.pageSize(), page.offset()));
    }

    @PatchMapping("/limits")
    ApiResponse<FleetView> setFleetLimit(@PathVariable Long fleetId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "creditLimit");
        return ok(service.setFleetLimit(identity.currentActor(), MembershipWeb.positiveId(fleetId, "fleetId"),
                MembershipWeb.amount(body, "creditLimit", 12, 2)));
    }

    @PatchMapping("/members/{userId}/limits")
    ApiResponse<MemberProfile> setMemberLimit(@PathVariable Long fleetId, @PathVariable Long userId,
                                             @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "memberMonthlyLimit");
        if (!body.has("memberMonthlyLimit")) {
            throw BusinessException.invalid("缺少 memberMonthlyLimit");
        }
        var limit = body.get("memberMonthlyLimit").isNull() ? null
                : MembershipWeb.amount(body, "memberMonthlyLimit", 12, 2);
        return ok(service.setMemberLimit(identity.currentActor(), MembershipWeb.positiveId(fleetId, "fleetId"),
                MembershipWeb.positiveId(userId, "userId"), limit));
    }

    @GetMapping("/usage")
    ApiResponse<FleetUsage> usage(@PathVariable Long fleetId, @RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "period");
        return ok(service.usage(identity.currentActor(), MembershipWeb.positiveId(fleetId, "fleetId"),
                yearMonth(query.getFirst("period"))));
    }

    @GetMapping("/bill")
    ApiResponse<FleetBill> bill(@PathVariable Long fleetId, @RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "period", "page", "pageSize");
        var page = MembershipWeb.page(query);
        return ok(service.bill(identity.currentActor(), MembershipWeb.positiveId(fleetId, "fleetId"),
                yearMonth(query.getFirst("period")), page.page(), page.pageSize(), page.offset()));
    }

    private static YearMonth yearMonth(String period) {
        if (period == null || !period.matches("[1-9][0-9]{3}-[0-9]{2}")) {
            throw BusinessException.invalid("period 须为 YYYY-MM");
        }
        try {
            return YearMonth.parse(period);
        } catch (DateTimeParseException failure) {
            throw BusinessException.invalid("period 须为有效月份");
        }
    }

    private static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>("OK", "成功", data);
    }
}
