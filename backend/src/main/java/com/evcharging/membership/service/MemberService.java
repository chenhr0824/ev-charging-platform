package com.evcharging.membership.service;

import com.evcharging.membership.dto.CouponResult;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.dto.StartEligibility;
import com.evcharging.membership.dto.WalletResult;
import com.evcharging.membership.service.facade.MemberFacade;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Service
public class MemberService implements MemberFacade {
    private final FleetService fleets;
    private final CouponService coupons;
    private final WalletService wallet;

    public MemberService(FleetService fleets, CouponService coupons, WalletService wallet) {
        this.fleets = fleets;
        this.coupons = coupons;
        this.wallet = wallet;
    }

    @Override
    public StartEligibility lockAndValidateStart(CurrentActor actor, Long vehicleId, LocalDate periodStart) {
        return fleets.validateStart(actor, vehicleId, periodStart);
    }

    @Override
    public void lockForStop(Long userId, Long fleetId) {
        fleets.lockForStop(userId, fleetId);
    }

    @Override
    public CouponResult redeemCoupon(Long userId, Long orderId, Long stationId, Long issueId,
                                     BigDecimal orderAmount, Instant at, CurrentActor actor) {
        return coupons.redeemCoupon(userId, orderId, stationId, issueId, orderAmount, at, actor);
    }

    @Override
    public WalletResult debitForPayment(Long userId, Long orderId, Long paymentId, BigDecimal amount, String key) {
        return wallet.debit(userId, orderId, paymentId, amount, key);
    }

    @Override
    public WalletResult creditForRefund(Long userId, Long orderId, Long paymentId, Long refundId,
                                        BigDecimal amount, String key) {
        return wallet.credit(userId, orderId, paymentId, refundId, amount, key);
    }
}
