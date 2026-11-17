package com.evcharging.monitoring.mapper;

import com.evcharging.monitoring.entity.MonitorReading;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MonitorReadingMapper {
    int insert(MonitorReading reading);

    int batchInsert(@Param("list") List<MonitorReading> list);

    MonitorReading findLatestByPile(@Param("pileId") Long pileId);

    List<MonitorReading> findPileLatestAll();

    List<MonitorReading> findPage(@Param("pileId") Long pileId,
                                  @Param("from") LocalDateTime from,
                                  @Param("to") LocalDateTime to,
                                  @Param("offset") int offset,
                                  @Param("limit") int limit);

    long count(@Param("pileId") Long pileId,
               @Param("from") LocalDateTime from,
               @Param("to") LocalDateTime to);

    /** 最近一条采集时间，用于离线判定。 */
    LocalDateTime findLastCollectedAt(@Param("pileId") Long pileId);
}