package com.evcharging.billing.integration;

import com.evcharging.security.CurrentActor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * D 模块 MemberFacade 的 B 侧调用端口。用于会员开充校验、优惠券和钱包记账。
 * 所有方法都在 B 的外层事务中执行，不得另开独立事务。
 */
public interface MemberPort {

    StartEligibility lockAndValidateStart(CurrentActor actor, long vehicleId, LocalDate periodStart);

    void lockForStop(long userId, Long fleetId);

    CouponResult redeemCoupon(long userId, long orderId, long stationId, Long issueId,
                              BigDecimal orderAmount, Instant at, CurrentActor actor);

    WalletResult debitForPayment(long userId, long orderId, long paymentId, BigDecimal amount, String key);

    WalletResult creditForRefund(long userId, long orderId, long paymentId, long refundId,
                                 BigDecimal amount, String key);

    record StartEligibility(long userId, long vehicleId, Long fleetId, LocalDate quotaPeriodStart,
                            BigDecimal quotaReservedAmount) {
    }

    record CouponResult(Long issueId, BigDecimal discountAmount, Long redemptionId) {
    }

    record WalletResult(Long accountTransactionId, BigDecimal balanceAfter) {
    }
}
