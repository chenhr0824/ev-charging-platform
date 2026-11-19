package com.evcharging.billing.mapper;

import com.evcharging.billing.entity.PaymentRefund;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PaymentRefundMapper {
    int insert(PaymentRefund refund);

    PaymentRefund selectByIdempotencyKey(@Param("idempotencyKey") String idempotencyKey);

    PaymentRefund selectByIdForUpdate(@Param("id") long id);

    BigDecimal sumReservedByPayment(@Param("paymentId") long paymentId);

    BigDecimal sumSucceededByOrder(@Param("orderId") long orderId);

    List<PaymentRefund> selectPageByOrder(@Param("orderId") long orderId,
                                           @Param("status") String status,
                                           @Param("offset") int offset,
                                           @Param("limit") int limit);

    long countByOrder(@Param("orderId") long orderId, @Param("status") String status);

    int markSucceeded(@Param("id") long id,
                      @Param("transactionNo") String transactionNo,
                      @Param("completedAt") LocalDateTime completedAt);

    List<PaymentRefund> selectSucceededByOrderBetween(@Param("orderId") long orderId,
                                                      @Param("from") LocalDateTime from,
                                                      @Param("to") LocalDateTime to);

    List<PaymentRefund> selectSucceededByOrder(@Param("orderId") long orderId);

    List<PaymentRefund> selectAllByOrder(@Param("orderId") long orderId);
}
