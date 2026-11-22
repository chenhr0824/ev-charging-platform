package com.evcharging.assets.dto;

import java.math.BigDecimal;

public record GunContext(Long gunId, Long pileId, Long stationId, Long operatorId,
                         BigDecimal maxPowerKw) {
    public GunContext {
        maxPowerKw = maxPowerKw.setScale(2, java.math.RoundingMode.UNNECESSARY);
    }
}
