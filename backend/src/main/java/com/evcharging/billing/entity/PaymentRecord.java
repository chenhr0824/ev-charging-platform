package com.evcharging.billing.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class PaymentRecord {
    public Long id;
    public String paymentNo;
    public Long orderId;
    public String paymentChannel;
    public String transactionNo;
    public BigDecimal amount;
    public LocalDateTime paidAt;
    public LocalDateTime createdAt;
}
