package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;

public record FleetView(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        @JsonSerialize(using = ToStringSerializer.class) Long accountId,
        String fleetName,
        String contactPhoneMask,
        @JsonSerialize(using = ToStringSerializer.class) BigDecimal creditLimit,
        String status) {
}
