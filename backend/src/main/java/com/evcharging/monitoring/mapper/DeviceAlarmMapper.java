package com.evcharging.monitoring.mapper;

import com.evcharging.monitoring.entity.DeviceAlarm;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface DeviceAlarmMapper {
    int insert(DeviceAlarm alarm);

    DeviceAlarm findById(@Param("id") Long id);

    DeviceAlarm findActiveByKey(@Param("pileId") Long pileId,
                                @Param("gunId") Long gunId,
                                @Param("alarmCode") String alarmCode);

    /** 列表按 occurredAt 筛选，时间区间左闭右开。 */
    List<DeviceAlarm> findPage(@Param("pileId") Long pileId,
                               @Param("gunId") Long gunId,
                               @Param("stationId") Long stationId,
                               @Param("status") String status,
                               @Param("alarmLevel") String alarmLevel,
                               @Param("from") LocalDateTime from,
                               @Param("to") LocalDateTime to,
                                 @Param("operatorIds") List<Long> operatorIds,
                               @Param("offset") int offset,
                               @Param("limit") int limit);

    long count(@Param("pileId") Long pileId,
               @Param("gunId") Long gunId,
               @Param("stationId") Long stationId,
               @Param("status") String status,
               @Param("alarmLevel") String alarmLevel,
               @Param("from") LocalDateTime from,
               @Param("to") LocalDateTime to,
               @Param("operatorIds") List<Long> operatorIds);

    List<DeviceAlarm> findActiveList(@Param("operatorIds") List<Long> operatorIds);

    int acknowledge(@Param("id") Long id, @Param("acknowledgedAt") LocalDateTime acknowledgedAt);

    int markProcessing(@Param("id") Long id, @Param("acknowledgedAt") LocalDateTime acknowledgedAt);

    /** 工单复核通过：记录恢复观察起点，状态保持 PROCESSING。 */
    int startRecoveryCheck(@Param("id") Long id, @Param("startedAt") LocalDateTime startedAt);

    int markRecovered(@Param("id") Long id,
                      @Param("recoveryCheckStartedAt") LocalDateTime startedAt,
                      @Param("recoveredAt") LocalDateTime recoveredAt);

    int close(@Param("id") Long id, @Param("closedAt") LocalDateTime closedAt);

    int escalate(@Param("id") Long id,
                 @Param("escalatedAt") LocalDateTime escalatedAt,
                 @Param("escalationLevel") Integer escalationLevel);

    /** 观察中再次异常时重计时。 */
    int resetRecoveryCheck(@Param("id") Long id);

    List<DeviceAlarm> findOverdue(@Param("now") LocalDateTime now);

    List<DeviceAlarm> findRecoveryDue(@Param("now") LocalDateTime now);
long countInRange(@Param("stationId") Long stationId,
                      @Param("from") LocalDateTime from,
                      @Param("to") LocalDateTime to,
                      @Param("onlyOpen") boolean onlyOpen,
                        @Param("onlyOverdue") boolean onlyOverdue,
                        @Param("operatorIds") List<Long> operatorIds);
}
