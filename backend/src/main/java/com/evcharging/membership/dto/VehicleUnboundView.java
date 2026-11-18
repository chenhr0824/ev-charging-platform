package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

public record VehicleUnboundView(
        @JsonSerialize(using = ToStringSerializer.class) Long bindingId,
        String status,
        Instant unboundAt) {
}
