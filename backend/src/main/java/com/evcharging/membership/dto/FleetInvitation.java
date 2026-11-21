package com.evcharging.membership.dto;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import java.time.Instant;
public record FleetInvitation(@JsonSerialize(using = ToStringSerializer.class) Long id,
        @JsonSerialize(using = ToStringSerializer.class) Long userId,
        @JsonSerialize(using = ToStringSerializer.class) Long fleetId, String fleetName, String status,
        @JsonSerialize(using = ToStringSerializer.class) Long createdBy, Instant createdAt) { }
