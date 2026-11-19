package com.evcharging.billing.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class ChargingRule {
    public Long id;
    public Long stationId;
    public String timeType;
    public Integer versionNo;
    public BigDecimal electricityPrice;
    public BigDecimal serviceFeePrice;
    public String serviceFeeMode;
    public Integer freeMinutes;
    public BigDecimal minimumAmount;
    public LocalDateTime effectiveFrom;
    public LocalDateTime effectiveTo;
    public LocalDateTime createdAt;
}
