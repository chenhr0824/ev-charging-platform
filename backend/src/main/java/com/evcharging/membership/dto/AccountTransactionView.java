package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.time.Instant;

public record AccountTransactionView(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        @JsonSerialize(using = ToStringSerializer.class) Long accountId,
        String bizType,
        String idempotencyKey,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal amount,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal balanceAfter,
        @JsonSerialize(using = ToStringSerializer.class) Long orderId,
        @JsonSerialize(using = ToStringSerializer.class) Long paymentId,
        @JsonSerialize(using = ToStringSerializer.class) Long paymentRefundId,
        String externalTxnNo,
        String remark,
        Instant createdAt) {
}
