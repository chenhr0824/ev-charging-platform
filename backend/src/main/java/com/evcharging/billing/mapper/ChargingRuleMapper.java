package com.evcharging.billing.mapper;

import com.evcharging.billing.entity.ChargingRule;
import com.evcharging.billing.entity.ChargingTimePeriod;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChargingRuleMapper {
    List<ChargingTimePeriod> selectTimePeriods(@Param("stationId") Long stationId);

    ChargingRule selectById(@Param("id") long id);

    List<ChargingRule> selectRulesForBilling(@Param("stationId") long stationId,
                                              @Param("from") LocalDateTime from,
                                              @Param("to") LocalDateTime to);

    List<ChargingRule> selectPage(@Param("stationId") long stationId,
                                  @Param("timeType") String timeType,
                                  @Param("effectiveAt") LocalDateTime effectiveAt,
                                  @Param("offset") int offset,
                                  @Param("limit") int limit);

    long countPage(@Param("stationId") long stationId,
                   @Param("timeType") String timeType,
                   @Param("effectiveAt") LocalDateTime effectiveAt);

    Integer selectMaxVersion(@Param("stationId") long stationId,
                             @Param("timeType") String timeType);

    long countOverlap(@Param("stationId") long stationId,
                      @Param("timeType") String timeType,
                      @Param("effectiveFrom") LocalDateTime effectiveFrom,
                      @Param("effectiveTo") LocalDateTime effectiveTo);

    int insert(ChargingRule rule);
}
