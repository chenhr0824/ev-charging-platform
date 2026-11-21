package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

public record CouponTarget(@JsonSerialize(using = ToStringSerializer.class) Long userId,
                           String phoneMask, String memberLevel,
                           @JsonSerialize(using = ToStringSerializer.class) Long fleetId) { }
