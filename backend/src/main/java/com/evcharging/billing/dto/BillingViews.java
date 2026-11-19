package com.evcharging.billing.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public final class BillingViews {
    private BillingViews() {
    }

    public record Order(
            Long id,
            String orderNo,
            Long userId,
            Long vehicleId,
            Long gunId,
            Long stationIdSnapshot,
            Long operatorIdSnapshot,
            Long fleetIdSnapshot,
            String quotaPeriodStart,
            BigDecimal quotaReservedAmount,
            OffsetDateTime startTime,
            OffsetDateTime endTime,
            BigDecimal energyKwh,
            BigDecimal startSoc,
            BigDecimal endSoc,
            String status,
            BigDecimal totalAmount,
            BigDecimal discountAmount,
            BigDecimal payableAmount,
            BigDecimal paidAmount,
            BigDecimal refundAmount,
            BigDecimal netPaidAmount,
            BigDecimal remainingPayableAmount,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {
    }

    public record BillingSegment(
            Long id,
            Long orderId,
            Integer segmentNo,
            String timeType,
            OffsetDateTime segmentStartAt,
            OffsetDateTime segmentEndAt,
            Long ruleId,
            BigDecimal energyKwh,
            BigDecimal electricityPriceSnapshot,
            String serviceFeeModeSnapshot,
            BigDecimal serviceFeePriceSnapshot,
            BigDecimal electricityAmount,
            BigDecimal serviceFeeAmount,
            BigDecimal totalAmount) {
    }

    public record Payment(
            Long id,
            String paymentNo,
            Long orderId,
            String channel,
            String transactionNo,
            BigDecimal amount,
            OffsetDateTime paidAt) {
    }

    public record Refund(
            Long id,
            String refundNo,
            String idempotencyKey,
            Long orderId,
            Long paymentId,
            String transactionNo,
            BigDecimal amount,
            String status,
            OffsetDateTime requestedAt,
            OffsetDateTime completedAt,
            String reason) {
    }

    public record ChargingRule(
            Long id,
            Long stationId,
            String timeType,
            Integer versionNo,
            BigDecimal electricityPrice,
            BigDecimal serviceFeePrice,
            String serviceFeeMode,
            Integer freeMinutes,
            BigDecimal minimumAmount,
            OffsetDateTime effectiveFrom,
            OffsetDateTime effectiveTo,
            OffsetDateTime createdAt) {
    }

    public record TimePeriod(Long id, String timeType, String startTime, String endTime) {
    }

    public record Summary(
            long orderCount,
            BigDecimal energyKwh,
            BigDecimal totalAmount,
            BigDecimal discountAmount,
            BigDecimal payableAmount,
            BigDecimal paidAmount,
            BigDecimal refundAmount,
            BigDecimal netPaidAmount) {
    }
}
