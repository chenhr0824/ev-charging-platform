package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.util.List;

public record CurrentActor(
        @JsonSerialize(using = ToStringSerializer.class) Long accountId,
        @JsonSerialize(using = ToStringSerializer.class) Long memberUserId,
        @JsonSerialize(using = ToStringSerializer.class) Long fleetId,
        List<String> roles,
        List<String> permissions,
        boolean allOperators,
        @JsonSerialize(contentUsing = ToStringSerializer.class) List<Long> operatorIds) {
    public CurrentActor {
        roles = List.copyOf(roles);
        permissions = List.copyOf(permissions);
        operatorIds = List.copyOf(operatorIds);
    }
}
