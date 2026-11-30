package com.evcharging.billing.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class ChargingOrder {
    public Long id;
    public String orderNo;
    public Long userId;
    public Long vehicleId;
    public Long gunId;
    public Long stationIdSnapshot;
    public Long operatorIdSnapshot;
    public Long fleetIdSnapshot;
    public LocalDate quotaPeriodStart;
    public BigDecimal quotaReservedAmount;
    public LocalDateTime startTime;
    public LocalDateTime endTime;
    public LocalDateTime lastMeterAt;
    public BigDecimal energyKwh;
    public BigDecimal startSoc;
    public BigDecimal endSoc;
    public String status;
    public BigDecimal totalAmount;
    public BigDecimal discountAmount;
    public BigDecimal payableAmount;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}
