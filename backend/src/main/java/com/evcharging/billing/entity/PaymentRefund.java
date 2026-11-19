package com.evcharging.billing.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class PaymentRefund {
    public Long id;
    public String refundNo;
    public String idempotencyKey;
    public Long orderId;
    public Long paymentId;
    public String transactionNo;
    public BigDecimal amount;
    public String status;
    public LocalDateTime requestedAt;
    public LocalDateTime completedAt;
    public String reason;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}
