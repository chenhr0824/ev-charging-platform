package com.evcharging.monitoring.service;

import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.service.facade.AssetFacade;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.monitoring.entity.DeviceAlarm;
import java.util.HashSet;
import org.springframework.stereotype.Service;

/** C 只管理故障事实；设备锁、桩枪状态及历史统一交给 A，避免各处复制转换代码。 */
@Service
public class MonitoringDeviceService {
    private final AssetFacade assets;

    public MonitoringDeviceService(AssetFacade assets) { this.assets = assets; }

    /** 先锁桩及相关枪，再读写告警/工单；和开充使用同一锁顺序。 */
    public void lock(Long pileId, Long gunId) { assets.lockDeviceContext(pileId, gunId); }

    public void refresh(DeviceAlarm alarm, CurrentActor actor, String eventId) {
        AssetActor assetActor = actor == null ? null : new AssetActor(actor.accountId(),
                new HashSet<>(actor.roles()), new HashSet<>(actor.permissions()),
                actor.allOperators(), new HashSet<>(actor.operatorIds()));
        // 定时扫描没有登录人，actor=null 表示系统事件，不伪造用户身份。
        if (alarm.getGunId() == null) {
            assets.refreshPile(alarm.getPileId(), "MONITORING", eventId, assetActor);
        } else {
            assets.refreshAvailability(alarm.getGunId(), "MONITORING", eventId, assetActor);
        }
    }
}
