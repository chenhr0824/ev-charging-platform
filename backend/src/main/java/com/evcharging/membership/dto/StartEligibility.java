package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.time.LocalDate;

public record StartEligibility(
        @JsonSerialize(using = ToStringSerializer.class) Long userId,
        @JsonSerialize(using = ToStringSerializer.class) Long vehicleId,
        @JsonSerialize(using = ToStringSerializer.class) Long fleetId,
        LocalDate quotaPeriodStart,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal quotaReservedAmount) {
}
