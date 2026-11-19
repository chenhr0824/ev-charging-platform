package com.evcharging.monitoring.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.time.LocalDateTime;

/** 设备告警 device_alarm。active_alarm_key 为数据库生成列，只读。 */
public class DeviceAlarm {
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;
    private String alarmCode;
    @JsonSerialize(using = ToStringSerializer.class)
    private Long ruleId;
    @JsonSerialize(using = ToStringSerializer.class)
    private Long stationIdSnapshot;
    @JsonSerialize(using = ToStringSerializer.class)
    private Long pileId;
    @JsonSerialize(using = ToStringSerializer.class)
    private Long gunId;
    private String alarmLevel;
    private LocalDateTime occurredAt;
    private LocalDateTime responseDeadline;
    private Integer recoveryCheckMinutes;
    private LocalDateTime acknowledgedAt;
    private LocalDateTime recoveryCheckStartedAt;
    private LocalDateTime recoveredAt;
    private LocalDateTime closedAt;
    private String status;
    private Integer escalationLevel;
    private LocalDateTime escalatedAt;
    @JsonIgnore
    private String activeAlarmKey;
    @JsonIgnore
    private LocalDateTime createdAt;
    @JsonIgnore
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getAlarmCode() { return alarmCode; }
    public void setAlarmCode(String alarmCode) { this.alarmCode = alarmCode; }
    public Long getRuleId() { return ruleId; }
    public void setRuleId(Long ruleId) { this.ruleId = ruleId; }
    public Long getStationIdSnapshot() { return stationIdSnapshot; }
    public void setStationIdSnapshot(Long stationIdSnapshot) { this.stationIdSnapshot = stationIdSnapshot; }
    public Long getPileId() { return pileId; }
    public void setPileId(Long pileId) { this.pileId = pileId; }
    public Long getGunId() { return gunId; }
    public void setGunId(Long gunId) { this.gunId = gunId; }
    public String getAlarmLevel() { return alarmLevel; }
    public void setAlarmLevel(String alarmLevel) { this.alarmLevel = alarmLevel; }
    public LocalDateTime getOccurredAt() { return occurredAt; }
    public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
    public LocalDateTime getResponseDeadline() { return responseDeadline; }
    public void setResponseDeadline(LocalDateTime responseDeadline) { this.responseDeadline = responseDeadline; }
    public Integer getRecoveryCheckMinutes() { return recoveryCheckMinutes; }
    public void setRecoveryCheckMinutes(Integer recoveryCheckMinutes) { this.recoveryCheckMinutes = recoveryCheckMinutes; }
    public LocalDateTime getAcknowledgedAt() { return acknowledgedAt; }
    public void setAcknowledgedAt(LocalDateTime acknowledgedAt) { this.acknowledgedAt = acknowledgedAt; }
    public LocalDateTime getRecoveryCheckStartedAt() { return recoveryCheckStartedAt; }
    public void setRecoveryCheckStartedAt(LocalDateTime recoveryCheckStartedAt) { this.recoveryCheckStartedAt = recoveryCheckStartedAt; }
    public LocalDateTime getRecoveredAt() { return recoveredAt; }
    public void setRecoveredAt(LocalDateTime recoveredAt) { this.recoveredAt = recoveredAt; }
    public LocalDateTime getClosedAt() { return closedAt; }
    public void setClosedAt(LocalDateTime closedAt) { this.closedAt = closedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getEscalationLevel() { return escalationLevel; }
    public void setEscalationLevel(Integer escalationLevel) { this.escalationLevel = escalationLevel; }
    public LocalDateTime getEscalatedAt() { return escalatedAt; }
    public void setEscalatedAt(LocalDateTime escalatedAt) { this.escalatedAt = escalatedAt; }
    public String getActiveAlarmKey() { return activeAlarmKey; }
    public void setActiveAlarmKey(String activeAlarmKey) { this.activeAlarmKey = activeAlarmKey; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}