package com.evcharging.monitoring.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 运行数据 monitor_reading（按月分区表）。 */
public class MonitorReading {
    private Long id;
    private Long pileId;
    private Long gunId;
    private Long gunKey;
    private LocalDateTime collectedAt;
    private BigDecimal outputVoltageV;
    private BigDecimal outputCurrentA;
    private BigDecimal powerKw;
    private BigDecimal moduleTempC;
    private Integer offlineDurationS;
    private String faultCode;
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getPileId() { return pileId; }
    public void setPileId(Long pileId) { this.pileId = pileId; }
    public Long getGunId() { return gunId; }
    public void setGunId(Long gunId) { this.gunId = gunId; }
    public Long getGunKey() { return gunKey; }
    public void setGunKey(Long gunKey) { this.gunKey = gunKey; }
    public LocalDateTime getCollectedAt() { return collectedAt; }
    public void setCollectedAt(LocalDateTime collectedAt) { this.collectedAt = collectedAt; }
    public BigDecimal getOutputVoltageV() { return outputVoltageV; }
    public void setOutputVoltageV(BigDecimal outputVoltageV) { this.outputVoltageV = outputVoltageV; }
    public BigDecimal getOutputCurrentA() { return outputCurrentA; }
    public void setOutputCurrentA(BigDecimal outputCurrentA) { this.outputCurrentA = outputCurrentA; }
    public BigDecimal getPowerKw() { return powerKw; }
    public void setPowerKw(BigDecimal powerKw) { this.powerKw = powerKw; }
    public BigDecimal getModuleTempC() { return moduleTempC; }
    public void setModuleTempC(BigDecimal moduleTempC) { this.moduleTempC = moduleTempC; }
    public Integer getOfflineDurationS() { return offlineDurationS; }
    public void setOfflineDurationS(Integer offlineDurationS) { this.offlineDurationS = offlineDurationS; }
    public String getFaultCode() { return faultCode; }
    public void setFaultCode(String faultCode) { this.faultCode = faultCode; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}