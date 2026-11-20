package com.evcharging.monitoring.mapper;

import com.evcharging.monitoring.entity.WorkOrderEvent;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WorkOrderEventMapper {
    int insert(WorkOrderEvent event);

    List<WorkOrderEvent> findByWorkOrderId(@Param("workOrderId") Long workOrderId);

    List<WorkOrderEvent> findPage(@Param("workOrderId") Long workOrderId,
                                  @Param("offset") int offset,
                                  @Param("limit") int limit);

    long countByWorkOrderId(@Param("workOrderId") Long workOrderId);
}