package com.evcharging.monitoring.mapper;

import com.evcharging.monitoring.entity.WorkOrderEvent;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WorkOrderEventMapper {
    int insert(WorkOrderEvent event);

    List<WorkOrderEvent> findByWorkOrderId(@Param("workOrderId") Long workOrderId);
}