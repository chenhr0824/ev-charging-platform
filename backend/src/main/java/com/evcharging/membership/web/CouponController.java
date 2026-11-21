package com.evcharging.membership.web;

import com.evcharging.common.ApiResponse;
import com.evcharging.common.BusinessException;
import com.evcharging.membership.dto.PageResult;
import com.evcharging.membership.dto.Coupon;
import com.evcharging.membership.dto.CouponActivity;
import com.evcharging.membership.dto.CouponIssueBatch;
import com.evcharging.membership.dto.CouponTarget;
import com.evcharging.membership.service.CouponService;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;

@RestController
@RequestMapping("/api")
public class CouponController {
    private final IdentityFacade identity;
    private final CouponService service;

    public CouponController(IdentityFacade identity, CouponService service) {
        this.identity = identity;
        this.service = service;
    }

    @GetMapping("/me/coupons")
    ApiResponse<PageResult<Coupon>> coupons(@RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "status", "stationId", "orderAmount", "page", "pageSize");
        var page = MembershipWeb.page(query);
        var station = query.getFirst("stationId");
        var amount = query.getFirst("orderAmount");
        return ok(service.coupons(identity.currentActor(), query.getFirst("status"),
                station == null ? null : MembershipWeb.positiveId(station, "stationId"),
                amount == null ? null : MembershipWeb.amount(amount, "orderAmount", 12, 2),
                page.page(), page.pageSize(), page.offset()));
    }

    @GetMapping("/coupon-activities")
    ApiResponse<PageResult<CouponActivity>> activities(@RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "status", "page", "pageSize");
        var page = MembershipWeb.page(query);
        return ok(service.activities(identity.currentActor(), query.getFirst("status"),
                page.page(), page.pageSize(), page.offset()));
    }

    @PostMapping("/coupon-activities")
    ResponseEntity<ApiResponse<CouponActivity>> create(@RequestBody JsonNode body) {
        MembershipWeb.fields(body, "activityName", "faceValue", "thresholdAmount", "validFrom", "validTo",
                "totalQuota", "applicableStationId", "targetMemberLevel", "targetFleetId", "targetUserId",
                "targetRule", "redeemRule");
        var quota = body.get("totalQuota");
        if (quota == null || !quota.isIntegralNumber() || !quota.canConvertToInt()) {
            throw BusinessException.invalid("totalQuota 必须是整数");
        }
        var draft = new CouponActivity.Draft(MembershipWeb.text(body, "activityName", 100),
                MembershipWeb.amount(body, "faceValue", 10, 2), MembershipWeb.amount(body, "thresholdAmount", 10, 2),
                instant(body, "validFrom"), instant(body, "validTo"), quota.intValue(),
                optionalId(body, "applicableStationId"), optionalText(body, "targetMemberLevel", 20),
                optionalId(body, "targetFleetId"), optionalId(body, "targetUserId"),
                optionalText(body, "targetRule", 500), optionalText(body, "redeemRule", 500));
        return ResponseEntity.status(HttpStatus.CREATED).body(ok(service.createActivity(identity.currentActor(), draft)));
    }

    @PostMapping("/coupon-activities/{activityId}/status")
    ApiResponse<CouponActivity> status(@PathVariable Long activityId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "status");
        return ok(service.changeStatus(identity.currentActor(), activityId, MembershipWeb.text(body, "status", 20)));
    }

    @PostMapping("/coupon-activities/{activityId}/issues")
    ResponseEntity<ApiResponse<CouponIssueBatch>> issue(@PathVariable Long activityId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "userIds");
        var result = service.issue(identity.currentActor(), activityId, MembershipWeb.ids(body, "userIds", 100));
        return ResponseEntity.status(HttpStatus.CREATED).body(ok(result));
    }

    @GetMapping("/coupon-activities/{activityId}/targets")
    ApiResponse<PageResult<CouponTarget>> targets(
            @PathVariable Long activityId, @RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "keyword", "page", "pageSize");
        var page = MembershipWeb.page(query);
        return ok(service.targets(identity.currentActor(), activityId, query.getFirst("keyword"),
                page.page(), page.pageSize(), page.offset()));
    }

    private static Long optionalId(JsonNode body, String field) {
        var value = body.get(field);
        return value == null || value.isNull() ? null : MembershipWeb.positiveId(body, field);
    }

    private static String optionalText(JsonNode body, String field, int limit) {
        var value = body.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual() || value.textValue().length() > limit) {
            throw BusinessException.invalid(field + " 必须是长度不超过 " + limit + " 的字符串或 null");
        }
        return value.textValue();
    }

    private static Instant instant(JsonNode body, String field) {
        var value = body.get(field);
        if (value == null || !value.isTextual()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TIME_RANGE", field + " 必须是带偏移的时间");
        }
        try {
            return OffsetDateTime.parse(value.textValue()).toInstant();
        } catch (DateTimeException failure) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TIME_RANGE", field + " 必须是带偏移的时间");
        }
    }

    private static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>("OK", "成功", data);
    }
}
