package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;

public record WalletResult(
        @JsonSerialize(using = ToStringSerializer.class) Long accountTransactionId,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal balanceAfter) {
}
