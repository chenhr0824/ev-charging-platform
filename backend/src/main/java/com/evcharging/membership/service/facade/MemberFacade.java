package com.evcharging.membership.service.facade;

import com.evcharging.membership.dto.CouponResult;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.dto.StartEligibility;
import com.evcharging.membership.dto.WalletResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public interface MemberFacade {
    StartEligibility lockAndValidateStart(CurrentActor actor, Long vehicleId, LocalDate periodStart);

    void lockForStop(Long userId, Long fleetId);

    CouponResult redeemCoupon(Long userId, Long orderId, Long stationId, Long issueId,
                              BigDecimal orderAmount, Instant at, CurrentActor actor);

    WalletResult debitForPayment(Long userId, Long orderId, Long paymentId, BigDecimal amount, String key);

    WalletResult creditForRefund(Long userId, Long orderId, Long paymentId, Long refundId,
                                 BigDecimal amount, String key);
}
