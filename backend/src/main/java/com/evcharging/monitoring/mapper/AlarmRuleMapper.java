package com.evcharging.monitoring.mapper;

import com.evcharging.monitoring.entity.AlarmRule;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AlarmRuleMapper {
    AlarmRule findById(@Param("id") Long id);

    AlarmRule findByCode(@Param("alarmCode") String alarmCode);

    List<AlarmRule> findAllEnabled();

    AlarmRule findOfflineRule();

    List<AlarmRule> findPage(@Param("enabled") Boolean enabled,
                             @Param("alarmLevel") String alarmLevel,
                             @Param("offset") int offset,
                             @Param("limit") int limit);

    long count(@Param("enabled") Boolean enabled, @Param("alarmLevel") String alarmLevel);

    int insert(AlarmRule rule);
}