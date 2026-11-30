package com.evcharging.billing.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public final class BillingRequests {
    private BillingRequests() {
    }

    public record StartOrder(@NotNull Long gunId, @NotNull Long vehicleId) {
    }

    public record MeterReading(@NotNull OffsetDateTime collectedAt,
                               @NotNull @DecimalMin("0") @Digits(integer = 7, fraction = 3) BigDecimal energyKwh) {
    }

    public record StopOrder(Long couponIssueId) {
    }

    public record CancelOrder(@NotBlank @Size(max = 255) String reason) {
    }

    public record Payment(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9-]{1,32}", message = "只能包含字母、数字和短横线，最多 32 位")
            String paymentNo,
            @NotBlank @Pattern(regexp = "BALANCE|WECHAT|ALIPAY|BANK_TRANSFER|CASH") String channel,
            @NotNull @DecimalMin(value = "0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount) {
    }

    public record Refund(
            @NotBlank @Size(max = 80) String idempotencyKey,
            @NotNull @DecimalMin(value = "0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
            @Size(max = 255) String reason) {
    }

    public record Review(@NotBlank @Pattern(regexp = "APPROVE|REJECT") String decision,
                         @Size(max = 500) String comment) {
    }

    public record CreateRule(
            @NotNull Long stationId,
            @NotBlank @Pattern(regexp = "PEAK|VALLEY|FLAT") String timeType,
            @NotNull @DecimalMin(value = "0") @Digits(integer = 6, fraction = 4) BigDecimal electricityPrice,
            @NotNull @DecimalMin(value = "0") @Digits(integer = 6, fraction = 4) BigDecimal serviceFeePrice,
            @NotBlank @Pattern(regexp = "BY_ENERGY|BY_DURATION") String serviceFeeMode,
            @Min(0) @Max(100000) Integer freeMinutes,
            @DecimalMin(value = "0") @Digits(integer = 10, fraction = 2) BigDecimal minimumAmount,
            @NotNull OffsetDateTime effectiveFrom,
            OffsetDateTime effectiveTo) {
    }
}
