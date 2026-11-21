package com.evcharging.billing.service;

import com.evcharging.billing.dto.BillingRequests;
import com.evcharging.billing.dto.BillingViews;
import com.evcharging.billing.entity.ChargingOrder;
import com.evcharging.billing.entity.PaymentRecord;
import com.evcharging.billing.entity.PaymentRefund;
import com.evcharging.billing.integration.MemberPort;
import com.evcharging.billing.mapper.ChargingOrderMapper;
import com.evcharging.billing.mapper.PaymentRecordMapper;
import com.evcharging.billing.mapper.PaymentRefundMapper;
import com.evcharging.common.BusinessException;
import com.evcharging.common.PageResult;
import com.evcharging.common.PageSupport;
import com.evcharging.common.TimeSupport;
import com.evcharging.security.CurrentActor;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final Set<String> REFUND_STATUSES =
            Set.of("PENDING", "SUCCEEDED", "FAILED", "CANCELLED");

    private final ChargingOrderMapper orderMapper;
    private final PaymentRecordMapper paymentMapper;
    private final PaymentRefundMapper refundMapper;
    private final com.evcharging.membership.mapper.WalletMapper walletMapper;
    private final MemberPort memberPort;
    private final BillingAccess access;
    private final BusinessNumberGenerator numbers;
    private final Clock clock;

    public PaymentService(ChargingOrderMapper orderMapper,
                          PaymentRecordMapper paymentMapper,
                          PaymentRefundMapper refundMapper,
                          MemberPort memberPort,
                          com.evcharging.membership.mapper.WalletMapper walletMapper,
                          BillingAccess access,
                          BusinessNumberGenerator numbers,
                          Clock clock) {
        this.orderMapper = orderMapper;
        this.paymentMapper = paymentMapper;
        this.refundMapper = refundMapper;
        this.memberPort = memberPort;
        this.walletMapper = walletMapper;
        this.access = access;
        this.numbers = numbers;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BillingViews.Payment pay(CurrentActor actor, long orderId, BillingRequests.Payment request) {
        ChargingOrder order = lockedOrder(actor, orderId);
        access.requireRead(actor, order);

        // 幂等重试优先于状态校验：支付成功后客户端重发同一 paymentNo 应拿回原结果，
        // 而不是因为订单已变为 PAID 得到 STATE_CONFLICT。
        PaymentRecord existing = paymentMapper.selectByPaymentNo(request.paymentNo());
        if (existing != null) {
            if (existing.orderId.equals(orderId) && existing.paymentChannel.equals(request.channel())
                    && existing.amount.compareTo(request.amount()) == 0) {
                return paymentView(existing);
            }
            throw BusinessException.conflict("IDEMPOTENCY_CONFLICT", "paymentNo 已用于其他支付内容");
        }
        if (!"PENDING_PAYMENT".equals(order.status)) {
            throw BusinessException.conflict("STATE_CONFLICT", "当前订单状态不允许支付");
        }
        if (!"BALANCE".equals(request.channel()) && !access.canManage(actor)) {
            throw BusinessException.forbidden("CHANNEL_FORBIDDEN", "V1 车主仅支持余额支付");
        }

        BigDecimal paid = value(paymentMapper.sumPaidByOrder(orderId));
        BigDecimal remaining = order.payableAmount.subtract(paid);
        if (remaining.signum() <= 0) {
            throw BusinessException.conflict("PAYMENT_EXCEEDS_DUE", "订单已无待付金额");
        }
        BigDecimal amount = request.amount().setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(remaining) > 0) {
            throw BusinessException.conflict("PAYMENT_EXCEEDS_DUE", "单笔支付不能超过剩余应付金额");
        }

        Instant now = clock.instant();
        PaymentRecord payment = new PaymentRecord();
        payment.paymentNo = request.paymentNo();
        payment.orderId = orderId;
        payment.paymentChannel = request.channel();
        payment.transactionNo = payment.paymentChannel + "-" + request.paymentNo();
        payment.amount = amount;
        payment.paidAt = TimeSupport.toDatabase(now);
        paymentMapper.insert(payment);

        if ("BALANCE".equals(payment.paymentChannel)) {
            memberPort.debitForPayment(order.userId, orderId, payment.id,
                amount, "PAY:" + request.paymentNo());
        }

        BigDecimal totalPaid = paid.add(amount);
        if (totalPaid.compareTo(order.payableAmount) >= 0) {
            orderMapper.updateStatus(orderId, "PAID");
        }
        return paymentView(payment);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BillingViews.Refund refund(CurrentActor actor, long paymentId, BillingRequests.Refund request) {
        access.requireBillingManage(actor);
        PaymentRecord snapshot = paymentMapper.selectById(paymentId);
        if (snapshot == null) {
            throw BusinessException.notFound("支付记录不存在");
        }
        ChargingOrder order = lockedOrder(actor, snapshot.orderId);
        access.requireRead(actor, order);
        PaymentRecord payment = paymentMapper.selectByIdForUpdate(paymentId);
        if (payment == null) {
            throw BusinessException.notFound("支付记录不存在");
        }

        PaymentRefund existing = refundMapper.selectByIdempotencyKey(request.idempotencyKey());
        if (existing != null) {
            if (existing.paymentId.equals(paymentId) && existing.orderId.equals(payment.orderId)
                    && existing.amount.compareTo(request.amount()) == 0) {
                return refundView(existing);
            }
            throw BusinessException.conflict("IDEMPOTENCY_CONFLICT", "幂等键已用于其他退款内容");
        }

        BigDecimal reserved = value(refundMapper.sumReservedByPayment(paymentId));
        BigDecimal amount = request.amount().setScale(2, RoundingMode.HALF_UP);
        if (reserved.add(amount).compareTo(payment.amount) > 0) {
            throw BusinessException.conflict("REFUND_EXCEEDS_PAID", "退款金额超过原支付可退余额");
        }

        Instant now = clock.instant();
        PaymentRefund refund = new PaymentRefund();
        refund.refundNo = numbers.refundNo();
        refund.idempotencyKey = request.idempotencyKey();
        refund.orderId = payment.orderId;
        refund.paymentId = paymentId;
        refund.amount = amount;
        refund.status = "PENDING";
        refund.requestedAt = TimeSupport.toDatabase(now);
        refund.reason = request.reason();
        refundMapper.insert(refund);

        String transactionNo = "REF-" + refund.refundNo;
        refundMapper.markSucceeded(refund.id, transactionNo, TimeSupport.toDatabase(now));
        if ("BALANCE".equals(payment.paymentChannel)) {
            memberPort.creditForRefund(order.userId, payment.orderId,
                paymentId, refund.id, amount, "REFUND:" + refund.refundNo);
        }
        PaymentRefund saved = refundMapper.selectByIdForUpdate(refund.id);
        return refundView(saved);
    }

    public PageResult<BillingViews.Payment> listPayments(CurrentActor actor, long orderId,
                                                          Integer page, Integer pageSize) {
        ChargingOrder order = orderMapper.selectById(orderId);
        access.requireRead(actor, order);
        int currentPage = PageSupport.page(page);
        int size = PageSupport.pageSize(pageSize);
        List<BillingViews.Payment> items = paymentMapper
                .selectPageByOrder(orderId, PageSupport.offset(currentPage, size), size)
                .stream().map(this::paymentView).toList();
        long total = paymentMapper.countByOrder(orderId);
        return new PageResult<>(items, total, currentPage, size);
    }

    public PageResult<BillingViews.Refund> listRefunds(CurrentActor actor, long orderId, String status,
                                                        Integer page, Integer pageSize) {
        ChargingOrder order = orderMapper.selectById(orderId);
        access.requireRead(actor, order);
        if (status != null && !REFUND_STATUSES.contains(status)) {
            throw BusinessException.validation("status 不是合法的退款状态");
        }
        int currentPage = PageSupport.page(page);
        int size = PageSupport.pageSize(pageSize);
        List<BillingViews.Refund> items = refundMapper
                .selectPageByOrder(orderId, status, PageSupport.offset(currentPage, size), size)
                .stream().map(this::refundView).toList();
        long total = refundMapper.countByOrder(orderId, status);
        return new PageResult<>(items, total, currentPage, size);
    }

    public BillingViews.Payment paymentView(PaymentRecord payment) {
        return new BillingViews.Payment(payment.id, payment.paymentNo, payment.orderId,
                payment.paymentChannel, payment.transactionNo,
                payment.amount.setScale(2, RoundingMode.HALF_UP),
                TimeSupport.toClient(payment.paidAt));
    }

    public BillingViews.Refund refundView(PaymentRefund refund) {
        return new BillingViews.Refund(refund.id, refund.refundNo, refund.idempotencyKey,
                refund.orderId, refund.paymentId, refund.transactionNo,
                refund.amount.setScale(2, RoundingMode.HALF_UP), refund.status,
                TimeSupport.toClient(refund.requestedAt),
                refund.completedAt == null ? null : TimeSupport.toClient(refund.completedAt),
                refund.reason);
    }

    private ChargingOrder lockedOrder(CurrentActor actor, long id) {
        ChargingOrder snapshot = orderMapper.selectById(id);
        access.requireRead(actor, snapshot);
        walletMapper.lockMemberStatus(snapshot.userId);
        return orderMapper.selectByIdForUpdate(id);
    }

    private BigDecimal value(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }
}
