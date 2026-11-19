package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.util.List;

public record FleetUsage(
        @JsonSerialize(using = ToStringSerializer.class) Long fleetId,
        String period,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal creditLimit,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal usedAmount,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal reservedAmount,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal remainingAmount,
        List<MemberUsage> items) {
    public record MemberUsage(
            @JsonSerialize(using = ToStringSerializer.class) Long userId,
            @JsonSerialize(using = ToStringSerializer.class) BigDecimal memberMonthlyLimit,
            @JsonSerialize(using = ToStringSerializer.class) BigDecimal usedAmount,
            @JsonSerialize(using = ToStringSerializer.class) BigDecimal reservedAmount,
            @JsonSerialize(using = ToStringSerializer.class) BigDecimal remainingAmount) {
    }
}
