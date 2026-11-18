package com.evcharging.membership.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.time.Instant;

public record Coupon(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        @JsonSerialize(using = ToStringSerializer.class) Long activityId,
        @JsonSerialize(using = ToStringSerializer.class) Long userId,
        String couponCode,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal faceValueSnapshot,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal thresholdSnapshot,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant validFrom,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant validTo,
        @JsonSerialize(using = ToStringSerializer.class) Long applicableStationIdSnapshot,
        String targetMemberLevelSnapshot,
        String status,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant issuedAt,
        Boolean eligible,
        String reason) {
}
