package com.evcharging.membership.service.facade;

import com.evcharging.membership.dto.CurrentActor;

public interface IdentityFacade {
    CurrentActor currentActor();

    void requirePermission(CurrentActor actor, String permission, Long operatorId);
}
