package com.evcharging.monitoring.service;

import com.evcharging.monitoring.dto.PileHeartbeat;
import com.evcharging.monitoring.mapper.PileHeartbeatMapper;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 心跳接收。取服务端接收时刻，不信任客户端时间。
 * 首次心跳时同时写入 monitoring_started_at，之后离线扫描以它为最早基准。
 * 待 A 的 AssetFacade 就绪后改为调用 Facade，本服务只保留入参校验。
 */
@Service
public class HeartbeatService {
    private final PileHeartbeatMapper pileMapper;

    public HeartbeatService(PileHeartbeatMapper pileMapper) {
        this.pileMapper = pileMapper;
    }

    @Transactional
    public Map<String, Object> record(Long pileId) {
        // 锁设备后重读，避免与离线扫描并发判断同一时刻的心跳
        PileHeartbeat pile = pileMapper.findForUpdate(pileId);
        if (pile == null) {
            throw MonitoringException.notFound("充电桩不存在：" + pileId);
        }
        if (Boolean.FALSE.equals(pile.getEnabled()) || pile.getRetiredAt() != null) {
            throw MonitoringException.stateConflict("桩已停用或已退役，不接受心跳：" + pileId);
        }
        LocalDateTime now = LocalDateTime.now();
        if (pile.getMonitoringStartedAt() == null) {
            pileMapper.startMonitoring(pileId, now);
        }
        pileMapper.recordHeartbeat(pileId, now);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pileId", String.valueOf(pileId));
        result.put("lastHeartbeatAt", now);
        return result;
    }
}