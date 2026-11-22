package com.evcharging.membership.dto;

import com.evcharging.common.PageResult;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record FleetBill(String period, Totals totals, PageResult<Order> orders) {
    public record Totals(long orderCount, BigDecimal energyKwh, BigDecimal payableAmount,
                         BigDecimal paidAmount, BigDecimal refundedAmount) {}

    public record Order(Long id, String orderNo, Long userId, String stationName, LocalDateTime startTime,
                        BigDecimal energyKwh, BigDecimal payableAmount, BigDecimal paidAmount,
                        BigDecimal refundedAmount, String status) {}
}
