package com.evcharging.billing.integration;

import com.evcharging.common.BusinessException;
import com.evcharging.common.TimeSupport;
import com.evcharging.security.CurrentActor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * D 模块 MemberFacade 落地前的本地演示适配器。
 *
 * 开充资格、额度与余额只读校验使用统一测试数据中的 D 表；优惠券核销和余额扣退
 * 需要 D 在事务内写自己的表，本适配器不越权写入，接入前会明确报错/标记模拟。
 */
@Component
public class LocalMemberAdapter implements MemberPort {
    private static final Logger log = LoggerFactory.getLogger(LocalMemberAdapter.class);
    private final BillingIntegrationMapper mapper;

    public LocalMemberAdapter(BillingIntegrationMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public StartEligibility lockAndValidateStart(CurrentActor actor, long vehicleId, LocalDate periodStart) {
        if (actor == null || actor.memberUserId() == null) {
            throw BusinessException.forbidden("当前账号没有会员身份，不能开充");
        }
        IntegrationRows.MemberRow member = mapper.selectMemberByAccount(actor.accountId());
        if (member == null || !"ACTIVE".equals(member.memberStatus)
                || !"ACTIVE".equals(member.accountStatus)) {
            throw BusinessException.forbidden("会员或登录账号不可用");
        }
        if (!member.userId.equals(actor.memberUserId())) {
            throw BusinessException.forbidden("会话会员身份不一致");
        }
        IntegrationRows.VehicleBindingRow binding = mapper.selectVehicleBinding(member.userId, vehicleId);
        if (binding == null || !"ACTIVE".equals(binding.bindingStatus)
                || !"ACTIVE".equals(binding.vehicleStatus)) {
            throw BusinessException.conflict("VEHICLE_NOT_BOUND", "该车辆未有效绑定到当前会员");
        }

        BigDecimal reserved = null;
        if (member.memberMonthlyLimit != null) {
            reserved = remaining(member.memberMonthlyLimit, member.userId, periodStart, true);
        }
        if (member.fleetId != null) {
            IntegrationRows.FleetRow fleet = mapper.selectFleet(member.fleetId);
            if (fleet == null || !"ACTIVE".equals(fleet.status)) {
                throw BusinessException.forbidden("所属车队不可用");
            }
            BigDecimal fleetRemaining = remaining(fleet.creditLimit, member.fleetId, periodStart, false);
            reserved = reserved == null ? fleetRemaining : reserved.min(fleetRemaining);
        }
        if (reserved != null && reserved.signum() <= 0) {
            throw BusinessException.conflict("QUOTA_EXCEEDED", "本月可用额度不足，不能开始充电");
        }
        return new StartEligibility(member.userId, vehicleId, member.fleetId, periodStart, reserved);
    }

    private BigDecimal remaining(BigDecimal limit, long ownerId, LocalDate periodStart, boolean member) {
        BigDecimal used = member
                ? mapper.selectMemberUsed(ownerId, periodStart)
                : mapper.selectFleetUsed(ownerId, periodStart);
        BigDecimal reserved = member
                ? mapper.selectMemberReserved(ownerId, periodStart)
                : mapper.selectFleetReserved(ownerId, periodStart);
        BigDecimal value = limit.subtract(used == null ? BigDecimal.ZERO : used)
                .subtract(reserved == null ? BigDecimal.ZERO : reserved);
        if (value.signum() <= 0) {
            throw BusinessException.conflict("QUOTA_EXCEEDED", "本月可用额度不足，不能开始充电");
        }
        return value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    @Override
    public CouponResult redeemCoupon(long userId, long orderId, long stationId, Long issueId,
                                     BigDecimal orderAmount, Instant at, CurrentActor actor) {
        if (issueId == null) {
            return new CouponResult(null, BigDecimal.ZERO.setScale(2), null);
        }
        IntegrationRows.CouponRow coupon = mapper.selectCoupon(issueId);
        if (coupon == null || !"UNUSED".equals(coupon.status)
                || !Long.valueOf(userId).equals(coupon.userId)) {
            throw BusinessException.conflict("COUPON_UNAVAILABLE", "优惠券不可用");
        }
        Instant from = TimeSupport.toInstant(coupon.validFrom);
        Instant to = TimeSupport.toInstant(coupon.validTo);
        if (at.isBefore(from) || !at.isBefore(to)) {
            throw BusinessException.conflict("COUPON_UNAVAILABLE", "优惠券不在有效期内");
        }
        if (coupon.applicableStationId != null && coupon.applicableStationId != stationId) {
            throw BusinessException.conflict("COUPON_UNAVAILABLE", "优惠券不适用于该场站");
        }
        if (orderAmount.compareTo(coupon.thresholdAmount) < 0) {
            throw BusinessException.conflict("COUPON_UNAVAILABLE", "订单金额未达到优惠券门槛");
        }
        // 核销记录属于 D 的 coupon_redemption / coupon_issue，必须由 D 在同一事务写入。
        throw BusinessException.conflict("COUPON_UNAVAILABLE",
                "优惠券核销待 D 模块 MemberFacade 接入，当前演示不写 D 业务表");
    }

    @Override
    public WalletResult debitForPayment(long userId, long orderId, long paymentId,
                                        BigDecimal amount, String key) {
        String status = mapper.selectWalletStatus(userId);
        BigDecimal balance = mapper.selectWalletBalance(userId);
        if (status == null || !"ACTIVE".equals(status)) {
            throw BusinessException.conflict("ACCOUNT_FROZEN", "余额账户不可用");
        }
        if (balance == null || balance.compareTo(amount) < 0) {
            throw BusinessException.conflict("BALANCE_INSUFFICIENT", "余额不足");
        }
        log.warn("演示模式：余额扣款未落 D 表 userId={} orderId={} paymentId={} amount={} key={}",
                userId, orderId, paymentId, amount, key);
        return new WalletResult(null, balance.subtract(amount), true);
    }

    @Override
    public WalletResult creditForRefund(long userId, long orderId, long paymentId, long refundId,
                                        BigDecimal amount, String key) {
        String status = mapper.selectWalletStatus(userId);
        BigDecimal balance = mapper.selectWalletBalance(userId);
        if (status == null || !"ACTIVE".equals(status)) {
            throw BusinessException.conflict("ACCOUNT_FROZEN", "余额账户不可用");
        }
        log.warn("演示模式：余额退款未落 D 表 userId={} orderId={} paymentId={} refundId={} amount={} key={}",
                userId, orderId, paymentId, refundId, amount, key);
        return new WalletResult(null, balance == null ? null : balance.add(amount), true);
    }
}
