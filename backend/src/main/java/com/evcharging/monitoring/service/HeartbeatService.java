package com.evcharging.monitoring.service;

import com.evcharging.assets.service.facade.AssetFacade;
import com.evcharging.monitoring.dto.PileHeartbeat;
import com.evcharging.monitoring.mapper.PileHeartbeatMapper;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 心跳接收。取服务端接收时刻，不信任客户端时间。
 * 字段写入交给 A 的 AssetFacade.recordHeartbeat（同一事务），
 * 本模块只做设备存在性与启停校验。
 */
@Service
public class HeartbeatService {
    private final PileHeartbeatMapper pileMapper;
    private final AssetFacade assetFacade;

    public HeartbeatService(PileHeartbeatMapper pileMapper, AssetFacade assetFacade) {
        this.pileMapper = pileMapper;
        this.assetFacade = assetFacade;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> record(Long pileId) {
        // 锁设备后重读，避免与离线扫描并发判断同一时刻的心跳
        PileHeartbeat pile = pileMapper.findForUpdate(pileId);
        if (pile == null) {
            throw MonitoringException.notFound("充电桩不存在：" + pileId);
        }
        if (Boolean.FALSE.equals(pile.getEnabled()) || pile.getRetiredAt() != null) {
            throw MonitoringException.stateConflict("桩已停用或已退役，不接受心跳：" + pileId);
        }

        Instant now = Instant.now();
        assetFacade.recordHeartbeat(pileId, now);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pileId", String.valueOf(pileId));
        result.put("lastHeartbeatAt", now);
        return result;
    }
}