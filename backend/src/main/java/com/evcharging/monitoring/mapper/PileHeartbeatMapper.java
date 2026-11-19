package com.evcharging.monitoring.mapper;

import com.evcharging.monitoring.dto.PileHeartbeat;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 只读读取 A 模块 charging_pile 的心跳与监控起点。
 * 写入（last_heartbeat_at / monitoring_started_at）已交给 A 的 AssetFacade.recordHeartbeat，
 * 本 Mapper 不再提供 UPDATE，避免绕过 A 的业务规则。
 */
@Mapper
public interface PileHeartbeatMapper {
    PileHeartbeat findById(@Param("pileId") Long pileId);

    /** 行锁重读：防止新心跳与离线扫描竞争（规范 5 节）。 */
    PileHeartbeat findForUpdate(@Param("pileId") Long pileId);

    /** 参与离线扫描的桩：已启用、未退役、monitoring_started_at 非空。 */
    List<PileHeartbeat> findMonitorable();
}