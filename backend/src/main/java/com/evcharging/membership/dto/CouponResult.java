package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;

public record CouponResult(
        @JsonSerialize(using = ToStringSerializer.class) Long issueId,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal discountAmount,
        @JsonSerialize(using = ToStringSerializer.class) Long redemptionId) {
}
