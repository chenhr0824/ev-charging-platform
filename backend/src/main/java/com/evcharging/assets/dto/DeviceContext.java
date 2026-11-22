package com.evcharging.assets.dto;

import java.util.List;

public record DeviceContext(Long pileId, Long stationId, Long operatorId, List<Long> gunIds) {
    public DeviceContext {
        gunIds = List.copyOf(gunIds);
    }
}
