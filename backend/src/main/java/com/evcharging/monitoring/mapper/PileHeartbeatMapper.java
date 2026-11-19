package com.evcharging.monitoring.mapper;

import com.evcharging.monitoring.dto.PileHeartbeat;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 读取 A 模块 charging_pile 的心跳与监控起点。
 * 状态与历史由 A 维护；C 只按契约回写 last_heartbeat_at / monitoring_started_at。
 * 待 A 的 AssetFacade 就绪后，写操作改为调用 Facade，本 Mapper 只保留只读查询。
 */
@Mapper
public interface PileHeartbeatMapper {
    PileHeartbeat findById(@Param("pileId") Long pileId);

    /** 行锁重读：防止新心跳与离线扫描竞争（规范 5 节）。 */
    PileHeartbeat findForUpdate(@Param("pileId") Long pileId);

    /** 参与离线扫描的桩：已启用、未退役、monitoring_started_at 非空。 */
    List<PileHeartbeat> findMonitorable();

    /** 校验枪确实属于该桩（采集写入前的归属检查）。 */
    int countGunOfPile(@Param("pileId") Long pileId, @Param("gunId") Long gunId);

    int recordHeartbeat(@Param("pileId") Long pileId, @Param("receivedAt") LocalDateTime receivedAt);

    /** 首次开始监控时写入起点。 */
    int startMonitoring(@Param("pileId") Long pileId, @Param("startedAt") LocalDateTime startedAt);
}