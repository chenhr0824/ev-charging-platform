package com.evcharging.assets.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AssetStateMapper {
    List<Map<String, Object>> lockGuns(@Param("pileId") long pileId);

    List<Map<String, Object>> activeAlarms(@Param("pileId") long pileId,
                                           @Param("currentRead") boolean currentRead);

    Integer offlineThresholdSeconds(@Param("currentRead") boolean currentRead);

    Long activeOrder(@Param("gunId") long gunId, @Param("currentRead") boolean currentRead);
}
