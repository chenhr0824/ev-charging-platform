package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.time.Instant;

public record MemberProfile(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        @JsonSerialize(using = ToStringSerializer.class) Long accountId,
        String phoneMask,
        String realNameStatus,
        String memberLevel,
        String registerChannel,
        Instant registeredAt,
        @JsonSerialize(using = ToStringSerializer.class) Long fleetId,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal memberMonthlyLimit,
        String status) {
}
