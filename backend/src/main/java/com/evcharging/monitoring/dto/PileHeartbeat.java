package com.evcharging.monitoring.dto;

import java.time.LocalDateTime;

/** A 模块 charging_pile 的心跳相关只读视图。 */
public class PileHeartbeat {
    private Long pileId;
    private Long stationId;
    private String status;
    private Boolean enabled;
    private LocalDateTime lastHeartbeatAt;
    private LocalDateTime monitoringStartedAt;
    private LocalDateTime retiredAt;

    public Long getPileId() { return pileId; }
    public void setPileId(Long pileId) { this.pileId = pileId; }
    public Long getStationId() { return stationId; }
    public void setStationId(Long stationId) { this.stationId = stationId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public LocalDateTime getLastHeartbeatAt() { return lastHeartbeatAt; }
    public void setLastHeartbeatAt(LocalDateTime lastHeartbeatAt) { this.lastHeartbeatAt = lastHeartbeatAt; }
    public LocalDateTime getMonitoringStartedAt() { return monitoringStartedAt; }
    public void setMonitoringStartedAt(LocalDateTime monitoringStartedAt) { this.monitoringStartedAt = monitoringStartedAt; }
    public LocalDateTime getRetiredAt() { return retiredAt; }
    public void setRetiredAt(LocalDateTime retiredAt) { this.retiredAt = retiredAt; }
}