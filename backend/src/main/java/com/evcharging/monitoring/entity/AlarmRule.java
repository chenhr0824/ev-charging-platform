package com.evcharging.monitoring.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.time.LocalDateTime;

/** 告警规则 alarm_rule。 */
public class AlarmRule {
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;
    private String alarmCode;
    private String alarmName;
    private String alarmLevel;
    private Integer responseMinutes;
    private Integer offlineThresholdSeconds;
    private Integer escalateAfterMinutes;
    private Integer recoveryCheckMinutes;
    private Boolean enabled;
    private String description;
    @JsonIgnore
    private LocalDateTime createdAt;
    @JsonIgnore
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getAlarmCode() { return alarmCode; }
    public void setAlarmCode(String alarmCode) { this.alarmCode = alarmCode; }
    public String getAlarmName() { return alarmName; }
    public void setAlarmName(String alarmName) { this.alarmName = alarmName; }
    public String getAlarmLevel() { return alarmLevel; }
    public void setAlarmLevel(String alarmLevel) { this.alarmLevel = alarmLevel; }
    public Integer getResponseMinutes() { return responseMinutes; }
    public void setResponseMinutes(Integer responseMinutes) { this.responseMinutes = responseMinutes; }
    public Integer getOfflineThresholdSeconds() { return offlineThresholdSeconds; }
    public void setOfflineThresholdSeconds(Integer offlineThresholdSeconds) { this.offlineThresholdSeconds = offlineThresholdSeconds; }
    public Integer getEscalateAfterMinutes() { return escalateAfterMinutes; }
    public void setEscalateAfterMinutes(Integer escalateAfterMinutes) { this.escalateAfterMinutes = escalateAfterMinutes; }
    public Integer getRecoveryCheckMinutes() { return recoveryCheckMinutes; }
    public void setRecoveryCheckMinutes(Integer recoveryCheckMinutes) { this.recoveryCheckMinutes = recoveryCheckMinutes; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}