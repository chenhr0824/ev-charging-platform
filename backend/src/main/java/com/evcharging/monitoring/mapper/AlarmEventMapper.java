package com.evcharging.monitoring.mapper;

import com.evcharging.monitoring.entity.AlarmEvent;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AlarmEventMapper {
    int insert(AlarmEvent event);

    List<AlarmEvent> findByAlarmId(@Param("alarmId") Long alarmId);

    List<AlarmEvent> findPage(@Param("alarmId") Long alarmId,
                              @Param("offset") int offset,
                              @Param("limit") int limit);

    long countByAlarmId(@Param("alarmId") Long alarmId);
}