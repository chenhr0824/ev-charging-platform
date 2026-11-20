package com.evcharging.monitoring.dto;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.LocalDateTime;

/** 上报一条运行采集数据。collectedAt 为空时取服务端当前时间。 */
public record ReadingIngestRequest(
        @NotNull(message = "pileId 不能为空") Long pileId,
        Long gunId,
        OffsetDateTime collectedAt,
        BigDecimal outputVoltageV,
        BigDecimal outputCurrentA,
        BigDecimal powerKw,
        BigDecimal moduleTempC,
        Integer offlineDurationS,
        String faultCode
) {
}