package com.evcharging.common;

import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface HealthMapper {
    int ping();
}
