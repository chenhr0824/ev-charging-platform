package com.evcharging.monitoring.mapper;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 看板汇总：读数按 collectedAt、告警按 occurredAt、工单按 assignedAt。 */
@Mapper
public interface MonitoringSummaryMapper {
    long countReadings(@Param("stationId") Long stationId,
                       @Param("from") LocalDateTime from,
                         @Param("to") LocalDateTime to,
                         @Param("operatorIds") List<Long> operatorIds);

    long countWorkOrders(@Param("stationId") Long stationId,
                         @Param("from") LocalDateTime from,
                         @Param("to") LocalDateTime to,
                           @Param("status") String status,
                           @Param("operatorIds") List<Long> operatorIds);
}
