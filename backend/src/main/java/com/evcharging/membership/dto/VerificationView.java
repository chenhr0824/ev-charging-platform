package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import java.time.Instant;

public record VerificationView(@JsonSerialize(using = ToStringSerializer.class) Long id,
        @JsonSerialize(using = ToStringSerializer.class) Long userId, String nameMask, String documentMask,
        String status, Instant submittedAt, Instant reviewedAt,
        @JsonSerialize(using = ToStringSerializer.class) Long reviewedBy, String reviewNote) { }
