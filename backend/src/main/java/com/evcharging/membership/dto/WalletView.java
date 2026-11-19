package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;

public record WalletView(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        @JsonSerialize(using = ToStringSerializer.class) Long userId,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal balance,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal frozenAmount,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal availableAmount,
        int version,
        String status) {
}
