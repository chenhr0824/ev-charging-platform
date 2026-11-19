package com.evcharging.billing.controller;

import com.evcharging.membership.service.facade.IdentityFacade;
import com.evcharging.security.CurrentActor;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class BillingActorProvider {
    private final IdentityFacade identity;

    public BillingActorProvider(IdentityFacade identity) {
        this.identity = identity;
    }

    public CurrentActor current() {
        var actor = identity.currentActor();
        return new CurrentActor(actor.accountId(), actor.memberUserId(), actor.fleetId(),
                Set.copyOf(actor.roles()), Set.copyOf(actor.permissions()),
                actor.allOperators(), Set.copyOf(actor.operatorIds()));
    }
}
