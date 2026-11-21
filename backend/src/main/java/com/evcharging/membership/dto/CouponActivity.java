package com.evcharging.membership.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.time.Instant;

public record CouponActivity(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        String activityName,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal faceValue,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal thresholdAmount,
        @JsonSerialize(using = ToStringSerializer.class) Long applicableStationId,
        String targetMemberLevel,
        @JsonSerialize(using = ToStringSerializer.class) Long targetFleetId,
        @JsonSerialize(using = ToStringSerializer.class) Long targetUserId,
        String targetRule,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant validFrom,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant validTo,
        int totalQuota,
        int issuedCount,
        @JsonSerialize(using = CountSerializer.class) long actualIssuedCount,
        @JsonSerialize(using = CountSerializer.class) long redeemedCount,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal redemptionRatePct,
        boolean countConsistent,
        String redeemRule,
        String status,
        @JsonSerialize(using = ToStringSerializer.class) Long createdByAccountId,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant createdAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant updatedAt) {

    public record Draft(String activityName, BigDecimal faceValue, BigDecimal thresholdAmount,
                        Instant validFrom, Instant validTo, int totalQuota, Long applicableStationId,
                        String targetMemberLevel, Long targetFleetId, Long targetUserId,
                        String targetRule, String redeemRule) {
    }
}
