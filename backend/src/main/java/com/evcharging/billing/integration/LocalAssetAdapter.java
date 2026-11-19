package com.evcharging.billing.integration;

import com.evcharging.common.BusinessException;
import com.evcharging.security.CurrentActor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * A 模块 AssetFacade 落地前的只读占枪适配器。
 * 只校验设备事实，不修改 A 的枪状态；同一枪的并发占枪由 B 的
 * uk_charging_order_active_gun 唯一键兜底。A 接入后替换本类。
 */
@Component
public class LocalAssetAdapter implements AssetPort {
    private static final Logger log = LoggerFactory.getLogger(LocalAssetAdapter.class);
    private final BillingIntegrationMapper mapper;

    public LocalAssetAdapter(BillingIntegrationMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public GunContext claimGun(long gunId, String sourceEventId, CurrentActor actor) {
        IntegrationRows.GunRow row = mapper.selectGun(gunId);
        if (row == null || row.gunEnabled == null || row.gunEnabled != 1
                || Boolean.TRUE.equals(row.gunRetired)
                || "FAULT".equals(row.gunStatus) || "OFFLINE".equals(row.gunStatus)
                || "OCCUPIED".equals(row.gunStatus)) {
            throw BusinessException.conflict("GUN_UNAVAILABLE", "该充电枪当前不可用");
        }
        if (row.pileEnabled == null || row.pileEnabled != 1
                || Boolean.TRUE.equals(row.pileRetired)
                || "FAULT".equals(row.pileStatus) || "OFFLINE".equals(row.pileStatus)) {
            throw BusinessException.conflict("GUN_UNAVAILABLE", "该充电枪所属充电桩当前不可用");
        }
        if (!"OPERATING".equals(row.stationStatus)) {
            throw BusinessException.conflict("GUN_UNAVAILABLE", "该充电枪所属场站当前未运营");
        }
        if (row.operatorEnabled == null || row.operatorEnabled != 1) {
            throw BusinessException.conflict("GUN_UNAVAILABLE", "该充电枪所属运营商已停用");
        }
        log.debug("只读占枪校验通过 gunId={} sourceEventId={}", gunId, sourceEventId);
        return new GunContext(row.gunId, row.pileId, row.stationId, row.operatorId, row.maxPowerKw);
    }

    @Override
    public void refreshAvailability(long gunId, String sourceModule, String sourceEventId, CurrentActor actor) {
        // A 负责设备状态和状态历史。B 停止/取消订单后，active_gun_id 唯一键自动释放；
        // A 实现 refreshAvailability 后由 A 重算 OCCUPIED/IDLE。
        log.debug("待 A 接入 refreshAvailability gunId={} sourceEventId={}", gunId, sourceEventId);
    }
}
