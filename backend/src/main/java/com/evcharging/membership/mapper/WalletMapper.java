package com.evcharging.membership.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface WalletMapper {
    String lockMemberStatus(@Param("userId") Long userId);

    AccountRow account(@Param("userId") Long userId, @Param("lock") boolean lock);

    TransactionRow findByKey(@Param("key") String key);

    TransactionRow findByPayment(@Param("paymentId") Long paymentId);

    TransactionRow findByRefund(@Param("refundId") Long refundId);

    BigDecimal findPaymentAmount(@Param("userId") Long userId, @Param("orderId") Long orderId,
                                 @Param("paymentId") Long paymentId);

    BigDecimal findRefundAmount(@Param("userId") Long userId, @Param("orderId") Long orderId,
                                @Param("paymentId") Long paymentId, @Param("refundId") Long refundId);

    int updateBalance(@Param("accountId") Long accountId, @Param("balance") BigDecimal balance,
                      @Param("at") LocalDateTime at);

    void insert(TransactionRow row);

    long transactionCount(@Param("accountId") Long accountId, @Param("bizType") String bizType,
                          @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    List<TransactionRow> transactions(@Param("accountId") Long accountId, @Param("bizType") String bizType,
                                      @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                                      @Param("offset") long offset, @Param("pageSize") int pageSize);

    record AccountRow(Long id, Long userId, BigDecimal balance, BigDecimal frozenAmount, int version, String status) {
    }

    record TransactionRow(Long id, Long accountId, String bizType, String idempotencyKey,
                          BigDecimal amount, BigDecimal balanceAfter, Long orderId, Long paymentId,
                          Long paymentRefundId, String externalTxnNo, String remark, LocalDateTime createdAt) {
    }
}
