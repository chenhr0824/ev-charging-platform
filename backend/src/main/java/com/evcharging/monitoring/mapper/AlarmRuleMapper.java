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

    /** 离线阈值规则（alarm_code = PILE_OFFLINE）。 */
    AlarmRule findOfflineRule();
}