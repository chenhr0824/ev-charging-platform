package com.evcharging.monitoring.service;

import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.AlarmRule;
import com.evcharging.monitoring.mapper.AlarmRuleMapper;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 告警规则查询与创建。 */
@Service
public class AlarmRuleService {
    private static final List<String> LEVELS = List.of("INFO", "WARNING", "MAJOR", "CRITICAL");

    private final AlarmRuleMapper ruleMapper;

    public AlarmRuleService(AlarmRuleMapper ruleMapper) {
        this.ruleMapper = ruleMapper;
    }

    public PageResult<AlarmRule> page(Boolean enabled, String alarmLevel, int page, int pageSize) {
        int p = PageResult.normalizePage(page);
        int size = PageResult.normalizePageSize(pageSize);
        long total = ruleMapper.count(enabled, alarmLevel);
        return PageResult.of(ruleMapper.findPage(enabled, alarmLevel, PageResult.offset(p, size), size),
                total, p, size);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AlarmRule create(AlarmRule rule) {
        if (rule.getAlarmCode() == null || rule.getAlarmCode().isBlank()) {
            throw MonitoringException.invalid("alarmCode 不能为空");
        }
        if (rule.getAlarmCode().contains(":")) {
            throw MonitoringException.invalid("alarmCode 不能包含冒号（与活动告警唯一键冲突）");
        }
        if (!LEVELS.contains(rule.getAlarmLevel())) {
            throw MonitoringException.invalid("alarmLevel 必须是 INFO/WARNING/MAJOR/CRITICAL");
        }
        if (ruleMapper.findByCode(rule.getAlarmCode()) != null) {
            throw MonitoringException.stateConflict("ALARM_RULE_EXISTS",
                    "告警码已存在：" + rule.getAlarmCode());
        }
        if (rule.getResponseMinutes() == null || rule.getResponseMinutes() <= 0) {
            throw MonitoringException.invalid("responseMinutes 必须为正整数");
        }
        if (rule.getEscalateAfterMinutes() == null || rule.getEscalateAfterMinutes() <= 0) {
            throw MonitoringException.invalid("escalateAfterMinutes 必须为正整数");
        }
        if (rule.getRecoveryCheckMinutes() == null || rule.getRecoveryCheckMinutes() <= 0) {
            throw MonitoringException.invalid("recoveryCheckMinutes 必须为正整数");
        }
        if (rule.getOfflineThresholdSeconds() != null && rule.getOfflineThresholdSeconds() <= 0) {
            throw MonitoringException.invalid("offlineThresholdSeconds 必须为正整数或留空");
        }
        if (rule.getEnabled() == null) {
            rule.setEnabled(Boolean.TRUE);
        }
        ruleMapper.insert(rule);
        return ruleMapper.findById(rule.getId());
    }
}