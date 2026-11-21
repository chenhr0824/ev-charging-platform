package com.evcharging.monitoring.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 单条记录的运营商归属。列表查询已在各自 Mapper 里按 operatorIds 收敛，
 * 这里只服务于按 ID 访问的接口：先取归属再校验，避免越权读到他方数据。
 */
@Mapper
public interface MonitoringScopeMapper {
    @org.apache.ibatis.annotations.Select("SELECT s.operator_id FROM charging_pile p JOIN station s ON s.id=p.station_id WHERE p.id=#{pileId}")
    Long findPileOperator(@Param("pileId") Long pileId);

    /** 场站所属运营商；场站不存在返回 null。 */
    Long findStationOperator(@Param("stationId") Long stationId);

    /** 工单关联告警的场站快照；记录缺失返回 null。 */
    Long findWorkOrderStation(@Param("workOrderId") Long workOrderId);
}