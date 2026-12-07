package com.evcharging.billing.integration;

import com.evcharging.membership.service.facade.MemberFacade;
import com.evcharging.security.CurrentActor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class BillingMemberAdapter implements MemberPort {
    private final MemberFacade members;

    private final com.evcharging.membership.mapper.WalletMapper wallets;

    public BillingMemberAdapter(MemberFacade members, com.evcharging.membership.mapper.WalletMapper wallets) {
        this.wallets = wallets;
        this.members = members;
    }

    private com.evcharging.membership.dto.CurrentActor identity(CurrentActor actor) {
        return new com.evcharging.membership.dto.CurrentActor(actor.accountId(), actor.memberUserId(),
                actor.fleetId(), List.copyOf(actor.roles()), List.copyOf(actor.permissions()),
                actor.allOperators(), List.copyOf(actor.operatorIds()));
    }

    @Override
    public StartEligibility lockAndValidateStart(CurrentActor actor, long vehicleId, LocalDate periodStart) {
        var result = members.lockAndValidateStart(identity(actor), vehicleId, periodStart);
        var account = wallets.account(result.userId(), false);
        if (account == null || !"ACTIVE".equals(account.status())) {
            throw com.evcharging.common.BusinessException.conflict("ACCOUNT_FROZEN", "余额账户不可用");
        }
        if (account.balance().subtract(account.frozenAmount()).signum() <= 0) {
            throw com.evcharging.common.BusinessException.conflict("BALANCE_INSUFFICIENT", "可用余额不足");
        }
        return new StartEligibility(result.userId(), result.vehicleId(), result.fleetId(),
                result.quotaPeriodStart(), result.quotaReservedAmount());
    }

    @Override
    public void lockForStop(long userId, Long fleetId) {
        members.lockForStop(userId, fleetId);
    }

    @Override
    public CouponResult redeemCoupon(long userId, long orderId, long stationId, Long issueId,
                                     BigDecimal amount, Instant at, CurrentActor actor) {
        var result = members.redeemCoupon(userId, orderId, stationId, issueId, amount, at, identity(actor));
        return new CouponResult(result.issueId(), result.discountAmount(), result.redemptionId());
    }

    @Override
    public WalletResult debitForPayment(long userId, long orderId, long paymentId, BigDecimal amount, String key) {
        var result = members.debitForPayment(userId, orderId, paymentId, amount, key);
        return new WalletResult(result.accountTransactionId(), result.balanceAfter());
    }

    @Override
    public WalletResult creditForRefund(long userId, long orderId, long paymentId, long refundId,
                                        BigDecimal amount, String key) {
        var result = members.creditForRefund(userId, orderId, paymentId, refundId, amount, key);
        return new WalletResult(result.accountTransactionId(), result.balanceAfter());
    }
}
