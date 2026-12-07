package com.evcharging.monitoring.mapper;

import com.evcharging.monitoring.entity.MonitorReading;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MonitorReadingMapper {
    int insert(MonitorReading reading);

    /** 按唯一键 (pile_id, gun_key, collected_at) 查已有采集。 */
    MonitorReading findBySampleKey(@Param("pileId") Long pileId,
                                      @Param("gunId") Long gunId,
                                      @Param("collectedAt") LocalDateTime collectedAt);

    MonitorReading findLatestByPile(@Param("pileId") Long pileId);

    MonitorReading findLatestByPileGun(@Param("pileId") Long pileId, @Param("gunId") Long gunId);

    List<MonitorReading> findPileLatestAll(@Param("operatorIds") List<Long> operatorIds);

    List<MonitorReading> findPage(@Param("pileId") Long pileId,
                                  @Param("gunId") Long gunId,
                                  @Param("from") LocalDateTime from,
                                  @Param("to") LocalDateTime to,
                                    @Param("operatorIds") List<Long> operatorIds,
                                  @Param("offset") int offset,
                                  @Param("limit") int limit);

    long count(@Param("pileId") Long pileId,
               @Param("gunId") Long gunId,
               @Param("from") LocalDateTime from,
                 @Param("to") LocalDateTime to,
                 @Param("operatorIds") List<Long> operatorIds);

    LocalDateTime findLastCollectedAt(@Param("pileId") Long pileId);

    long countInRange(@Param("stationId") Long stationId,
                      @Param("from") LocalDateTime from,
                      @Param("to") LocalDateTime to);
    /** 观察窗口内的设备采集，按时间递增，供恢复校验逐条检查间隔。 */
    List<MonitorReading> findObservationSamples(@Param("pileId") Long pileId,
            @Param("gunId") Long gunId, @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);
}
