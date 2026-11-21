package com.evcharging.membership.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import java.util.List;

public record PageResult<T>(List<T> items, @JsonSerialize(using = CountSerializer.class) long total, int page, int pageSize) {
    public PageResult { items = List.copyOf(items); }
}
