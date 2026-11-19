package com.evcharging.billing.mapper;

import com.evcharging.billing.service.BillingSummaryRow;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface BillingSummaryMapper {
    BillingSummaryRow selectOrderAggregate(@Param("stationId") Long stationId,
                                           @Param("from") LocalDateTime from,
                                           @Param("to") LocalDateTime to,
                                           @Param("userId") Long userId,
                                           @Param("operatorId") Long operatorId,
                                           @Param("operatorIds") List<Long> operatorIds);

    BigDecimal sumPayments(@Param("stationId") Long stationId,
                           @Param("from") LocalDateTime from,
                           @Param("to") LocalDateTime to,
                           @Param("userId") Long userId,
                           @Param("operatorId") Long operatorId,
                           @Param("operatorIds") List<Long> operatorIds);

    BigDecimal sumRefunds(@Param("stationId") Long stationId,
                          @Param("from") LocalDateTime from,
                          @Param("to") LocalDateTime to,
                          @Param("userId") Long userId,
                          @Param("operatorId") Long operatorId,
                          @Param("operatorIds") List<Long> operatorIds);
}
