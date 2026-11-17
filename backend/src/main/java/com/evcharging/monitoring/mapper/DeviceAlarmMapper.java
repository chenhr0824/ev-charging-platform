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

    List<DeviceAlarm> findPage(@Param("pileId") Long pileId,
                               @Param("stationId") Long stationId,
                               @Param("status") String status,
                               @Param("alarmLevel") String alarmLevel,
                               @Param("offset") int offset,
                               @Param("limit") int limit);

    long count(@Param("pileId") Long pileId,
               @Param("stationId") Long stationId,
               @Param("status") String status,
               @Param("alarmLevel") String alarmLevel);

    /** 未关闭的活动告警。 */
    List<DeviceAlarm> findActiveList();

    int acknowledge(@Param("id") Long id, @Param("acknowledgedAt") LocalDateTime acknowledgedAt);

    int markProcessing(@Param("id") Long id, @Param("acknowledgedAt") LocalDateTime acknowledgedAt);

    /** 工单复核通过后记录恢复观察起点，状态仍为 PROCESSING。 */
    int startRecoveryCheck(@Param("id") Long id, @Param("startedAt") LocalDateTime startedAt);

    int markRecovered(@Param("id") Long id,
                      @Param("recoveryCheckStartedAt") LocalDateTime startedAt,
                      @Param("recoveredAt") LocalDateTime recoveredAt);

    int close(@Param("id") Long id, @Param("closedAt") LocalDateTime closedAt);

    int escalate(@Param("id") Long id,
                 @Param("escalatedAt") LocalDateTime escalatedAt,
                 @Param("escalationLevel") Integer escalationLevel);

    /** 超过响应时限仍未确认的告警。 */
    List<DeviceAlarm> findOverdue(@Param("now") LocalDateTime now);

    /** 观察期已满、可置为 RECOVERED 的告警。 */
    List<DeviceAlarm> findRecoveryDue(@Param("now") LocalDateTime now);

    long countByStatus(@Param("status") String status);
}