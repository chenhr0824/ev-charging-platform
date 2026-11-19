package com.evcharging.billing.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 提供给 E 结算模块的只读事实 DTO，字段口径见业务接口规范第 8 节。
 */
public final class BillingFactViews {
    private BillingFactViews() {
    }

    public record OrderFacts(BillingViews.Order order,
                             List<BillingViews.BillingSegment> segments,
                             List<BillingViews.Payment> payments,
                             List<BillingViews.Refund> refunds) {
    }

    public record PeriodOrderFacts(Long orderId,
                                   Long userId,
                                   Long stationIdSnapshot,
                                   Long operatorIdSnapshot,
                                   OffsetDateTime endTime,
                                   BigDecimal periodEnergyKwh,
                                   List<BillingViews.BillingSegment> billingSegments,
                                   List<BillingViews.Payment> periodPayments,
                                   List<BillingViews.Refund> periodRefunds,
                                   List<BillingViews.Payment> allSuccessfulPayments,
                                   List<BillingViews.Refund> allSuccessfulRefunds) {
    }
}
