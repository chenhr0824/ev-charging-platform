package com.evcharging.billing.mapper;

import com.evcharging.billing.entity.PaymentRecord;
import java.math.BigDecimal;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PaymentRecordMapper {
    int insert(PaymentRecord payment);

    PaymentRecord selectById(@Param("id") long id);

    PaymentRecord selectByIdForUpdate(@Param("id") long id);

    PaymentRecord selectByPaymentNo(@Param("paymentNo") String paymentNo);

    BigDecimal sumPaidByOrder(@Param("orderId") long orderId);

    List<PaymentRecord> selectPageByOrder(@Param("orderId") long orderId,
                                           @Param("offset") int offset,
                                           @Param("limit") int limit);

    long countByOrder(@Param("orderId") long orderId);

    List<PaymentRecord> selectByOrderBetween(@Param("orderId") long orderId,
                                             @Param("from") java.time.LocalDateTime from,
                                             @Param("to") java.time.LocalDateTime to);

    List<PaymentRecord> selectAllByOrder(@Param("orderId") long orderId);
}
