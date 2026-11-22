package com.evcharging.billing.mapper;

import com.evcharging.billing.entity.ChargingOrder;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChargingOrderMapper {
    int insert(ChargingOrder order);

    ChargingOrder selectById(@Param("id") long id);

    ChargingOrder selectByIdForUpdate(@Param("id") long id);

    List<ChargingOrder> selectPage(@Param("status") String status,
                                   @Param("stationId") Long stationId,
                                   @Param("from") LocalDateTime from,
                                   @Param("to") LocalDateTime to,
                                   @Param("userId") Long userId,
                                   @Param("operatorId") Long operatorId,
                                   @Param("operatorIds") List<Long> operatorIds,
                                   @Param("offset") int offset,
                                   @Param("limit") int limit);

    long countPage(@Param("status") String status,
                   @Param("stationId") Long stationId,
                   @Param("from") LocalDateTime from,
                   @Param("to") LocalDateTime to,
                   @Param("userId") Long userId,
                   @Param("operatorId") Long operatorId,
                   @Param("operatorIds") List<Long> operatorIds);

    int updateMeter(ChargingOrder order);

    int updateAfterStop(ChargingOrder order);

    int updateStatus(@Param("id") long id, @Param("status") String status);

    List<ChargingOrder> selectPeriodCandidates(@Param("operatorId") long operatorId,
                                               @Param("stationId") Long stationId,
                                               @Param("from") LocalDateTime from,
                                               @Param("to") LocalDateTime to,
                                               @Param("offset") int offset,
                                               @Param("limit") int limit);

    long countPeriodCandidates(@Param("operatorId") long operatorId,
                               @Param("stationId") Long stationId,
                               @Param("from") LocalDateTime from,
                               @Param("to") LocalDateTime to);
}
