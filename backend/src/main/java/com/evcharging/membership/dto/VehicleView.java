package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.time.Instant;

public record VehicleView(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        @JsonSerialize(using = ToStringSerializer.class) Long bindingId,
        String plateMask,
        String model,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal batteryCapacityKwh,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal maxChargePowerKw,
        boolean fastChargeSupported,
        String status,
        Instant boundAt) {
}
