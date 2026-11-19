package com.evcharging.billing.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class OrderBillingDetail {
    public Long id;
    public Long orderId;
    public Integer segmentNo;
    public String timeType;
    public LocalDateTime segmentStartAt;
    public LocalDateTime segmentEndAt;
    public Long ruleId;
    public BigDecimal energyKwh;
    public BigDecimal electricityPriceSnapshot;
    public String serviceFeeModeSnapshot;
    public BigDecimal serviceFeePriceSnapshot;
    public BigDecimal electricityAmount;
    public BigDecimal serviceFeeAmount;
    public BigDecimal totalAmount;
    public LocalDateTime createdAt;
}
