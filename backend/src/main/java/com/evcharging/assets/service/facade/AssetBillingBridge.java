package com.evcharging.assets.service.facade;

import com.evcharging.assets.dto.DeviceContext;
import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.service.AssetException;
import com.evcharging.billing.integration.AssetPort;
import com.evcharging.common.BusinessException;
import com.evcharging.security.CurrentActor;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** A-side implementation that the B adapter can delegate to inside its order transaction. */
@Component
public class AssetBillingBridge implements AssetPort {
    private final AssetFacade assets;

    public AssetBillingBridge(AssetFacade assets) {
        this.assets = assets;
    }

    /** Locks the device in the caller's transaction before B locks an order row. */
    public DeviceContext lockDeviceContext(long pileId, Long gunId) {
        return assets.lockDeviceContext(pileId, gunId);
    }

    public AssetPort.GunContext claimGun(long gunId, String sourceEventId, CurrentActor actor) {
        try {
            var gun = assets.claimGun(gunId, sourceEventId, assetActor(actor));
            return new AssetPort.GunContext(gun.gunId(), gun.pileId(), gun.stationId(),
                    gun.operatorId(), gun.maxPowerKw());
        } catch (AssetException failure) {
            throw businessFailure(failure);
        }
    }

    public void lockForStop(long gunId) {
        try {
            assets.lockGunForStop(gunId);
        } catch (AssetException failure) {
            throw businessFailure(failure);
        }
    }

    public void refreshAvailability(long gunId, String sourceModule, String sourceEventId, CurrentActor actor) {
        try {
            String source = sourceModule == null ? null : sourceModule.toUpperCase(Locale.ROOT);
            assets.refreshAvailability(gunId, source, sourceEventId, assetActor(actor));
        } catch (AssetException failure) {
            throw businessFailure(failure);
        }
    }

    private static AssetActor assetActor(CurrentActor actor) {
        return actor == null ? null : new AssetActor(actor.accountId(), actor.roles(),
                actor.permissions(), actor.allOperators(), actor.operatorIds());
    }

    private static BusinessException businessFailure(AssetException failure) {
        return new BusinessException(HttpStatus.valueOf(failure.status()), failure.code(), failure.getMessage());
    }
}
