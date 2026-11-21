package com.evcharging.membership.service;

import com.evcharging.common.BusinessException;
import com.evcharging.membership.dto.PageResult;
import com.evcharging.membership.dto.AccountTransactionView;
import com.evcharging.membership.dto.WalletResult;
import com.evcharging.membership.dto.WalletView;
import com.evcharging.membership.mapper.WalletMapper;
import com.evcharging.membership.mapper.WalletMapper.TransactionRow;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class WalletService {
    private static final BigDecimal MAX_MONEY = new BigDecimal("9999999999.99");
    private static final Set<String> BIZ_TYPES = Set.of("RECHARGE", "PAYMENT", "REFUND", "ADJUST");
    private final WalletMapper mapper;
    private final boolean demoRechargeEnabled;

    public WalletService(WalletMapper mapper,
                         @Value("${ev-charging.membership.demo-recharge-enabled:false}") boolean demoRechargeEnabled) {
        this.mapper = mapper;
        this.demoRechargeEnabled = demoRechargeEnabled;
    }

    public WalletView wallet(Long userId) {
        var account = account(userId, false);
        return new WalletView(account.id(), account.userId(), account.balance(), account.frozenAmount(),
                account.balance().subtract(account.frozenAmount()), account.version(), account.status());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<AccountTransactionView> transactions(Long userId, String bizType, Instant from, Instant to,
                                                          int page, int pageSize, long offset) {
        if (bizType != null && !BIZ_TYPES.contains(bizType)) {
            throw BusinessException.invalid("bizType 无效");
        }
        if (from != null && to != null && !from.isBefore(to)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TIME_RANGE", "from 必须早于 to");
        }
        var accountId = account(userId, false).id();
        var fromUtc = utc(from);
        var toUtc = utc(to);
        var count = mapper.transactionCount(accountId, bizType, fromUtc, toUtc);
        var items = mapper.transactions(accountId, bizType, fromUtc, toUtc, offset, pageSize)
                .stream().map(WalletService::view).toList();
        return new PageResult<>(items, count, page, pageSize);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RechargeResult recharge(Long userId, BigDecimal amount, String key) {
        if (!demoRechargeEnabled) {
            throw new org.springframework.security.access.AccessDeniedException("Demo recharge is disabled");
        }
        var requested = new Change("RECHARGE", key, money(amount), null, null, null);
        var memberStatus = mapper.lockMemberStatus(userId);
        if (!"ACTIVE".equals(memberStatus)) {
            throw BusinessException.conflict("STATE_CONFLICT", "会员当前不可充值");
        }
        var account = account(userId, true);
        var previous = mapper.findByKey(key);
        if (previous != null) {
            return new RechargeResult(view(verifyReplay(previous, account.id(), requested)), true);
        }
        return new RechargeResult(view(append(account, requested)), false);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public WalletResult debit(Long userId, Long orderId, Long paymentId, BigDecimal amount, String key) {
        var requested = new Change("PAYMENT", key, money(amount).negate(), orderId, paymentId, null);
        var account = account(userId, true);
        var previous = mapper.findByKey(key);
        if (previous == null) {
            previous = mapper.findByPayment(paymentId);
        }
        if (previous != null) {
            return result(verifyReplay(previous, account.id(), requested));
        }
        verifyPaymentFact(mapper.findPaymentAmount(userId, orderId, paymentId), amount);
        return result(append(account, requested));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public WalletResult credit(Long userId, Long orderId, Long paymentId, Long refundId, BigDecimal amount, String key) {
        var requested = new Change("REFUND", key, money(amount), orderId, paymentId, refundId);
        var account = account(userId, true);
        var previous = mapper.findByKey(key);
        if (previous == null) {
            previous = mapper.findByRefund(refundId);
        }
        if (previous != null) {
            return result(verifyReplay(previous, account.id(), requested));
        }
        verifyPaymentFact(mapper.findRefundAmount(userId, orderId, paymentId, refundId), amount);
        var originalDebit = mapper.findByPayment(paymentId);
        if (originalDebit == null || !account.id().equals(originalDebit.accountId())
                || !orderId.equals(originalDebit.orderId())) {
            throw BusinessException.conflict("STATE_CONFLICT", "原余额扣款流水不存在");
        }
        return result(append(account, requested));
    }

    private WalletMapper.AccountRow account(Long userId, boolean lock) {
        var account = mapper.account(userId, lock);
        if (account == null) {
            throw BusinessException.notFound("余额账户不存在");
        }
        return account;
    }

    private TransactionRow append(WalletMapper.AccountRow account, Change change) {
        if (!"ACTIVE".equals(account.status())) {
            throw BusinessException.conflict("ACCOUNT_FROZEN", "余额账户当前不可用");
        }
        var next = account.balance().add(change.amount());
        if (change.amount().signum() < 0 && next.compareTo(account.frozenAmount()) < 0) {
            throw BusinessException.conflict("BALANCE_INSUFFICIENT", "可用余额不足");
        }
        if (next.compareTo(MAX_MONEY) > 0) {
            throw BusinessException.conflict("STATE_CONFLICT", "余额超出账户上限");
        }
        var now = utc(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        var demo = "RECHARGE".equals(change.bizType());
        try {
            mapper.insert(new TransactionRow(null, account.id(), change.bizType(), change.key(), change.amount(),
                    next, change.orderId(), change.paymentId(), change.refundId(),
                    demo ? "DEMO-" + UUID.randomUUID() : null, demo ? "演示充值，未收取真实款项" : null, now));
        } catch (DuplicateKeyException failure) {
            throw BusinessException.conflict("IDEMPOTENCY_CONFLICT", "流水编号或幂等键冲突");
        }
        mapper.updateBalance(account.id(), next, now);
        return mapper.findByKey(change.key());
    }

    private static TransactionRow verifyReplay(TransactionRow previous, Long accountId, Change request) {
        if (!accountId.equals(previous.accountId()) || !request.bizType().equals(previous.bizType())
                || request.amount().compareTo(previous.amount()) != 0
                || !Objects.equals(request.orderId(), previous.orderId())
                || !Objects.equals(request.paymentId(), previous.paymentId())
                || !Objects.equals(request.refundId(), previous.paymentRefundId())) {
            throw BusinessException.conflict("IDEMPOTENCY_CONFLICT", "幂等键已用于其他业务事实");
        }
        return previous;
    }

    private static void verifyPaymentFact(BigDecimal recorded, BigDecimal requested) {
        if (recorded == null || recorded.compareTo(requested) != 0) {
            throw BusinessException.conflict("STATE_CONFLICT", "余额变动与成功交易记录不一致");
        }
    }

    private static BigDecimal money(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2 || amount.compareTo(MAX_MONEY) > 0) {
            throw BusinessException.invalid("金额必须为正数，最多两位小数且不超出账户精度");
        }
        return amount.setScale(2);
    }

    private static LocalDateTime utc(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static AccountTransactionView view(TransactionRow row) {
        return new AccountTransactionView(row.id(), row.accountId(), row.bizType(), row.idempotencyKey(),
                row.amount(), row.balanceAfter(), row.orderId(), row.paymentId(), row.paymentRefundId(),
                row.externalTxnNo(), row.remark(), row.createdAt().toInstant(ZoneOffset.UTC));
    }

    private static WalletResult result(TransactionRow row) {
        return new WalletResult(row.id(), row.balanceAfter());
    }

    private record Change(String bizType, String key, BigDecimal amount, Long orderId, Long paymentId, Long refundId) {
        private Change {
            if (key == null || key.isBlank() || key.length() > 80 || key.chars().anyMatch(Character::isISOControl)) {
                throw BusinessException.invalid("idempotencyKey 必须为 1–80 个有效字符");
            }
            if ("PAYMENT".equals(bizType) || "REFUND".equals(bizType)) {
                if (orderId == null || orderId <= 0 || paymentId == null || paymentId <= 0
                        || ("REFUND".equals(bizType) && (refundId == null || refundId <= 0))) {
                    throw BusinessException.invalid("订单、支付或退款 ID 无效");
                }
            }
        }
    }

    public record RechargeResult(AccountTransactionView transaction, boolean replayed) {
    }
}
