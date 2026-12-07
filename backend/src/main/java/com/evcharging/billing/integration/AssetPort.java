package com.evcharging.billing.integration;

import com.evcharging.security.CurrentActor;
import java.math.BigDecimal;

/**
 * A 模块 AssetFacade 的 B 侧调用端口。A 实现后替换本地只读适配器。
 */
public interface AssetPort {

    GunContext claimGun(long gunId, String sourceEventId, CurrentActor actor);

    void lockForStop(long gunId);

    void refreshAvailability(long gunId, String sourceModule, String sourceEventId, CurrentActor actor);

    record GunContext(long gunId, long pileId, long stationId, long operatorId, BigDecimal maxPowerKw) {
    }
}
