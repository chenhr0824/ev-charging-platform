package com.evcharging.security;

import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.service.facade.IdentityFacade;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

@Service
class AccountIdentityService implements IdentityFacade {
    private final AccountMapper accounts;
    private final OperatorScopeProperties scopes;

    AccountIdentityService(AccountMapper accounts, OperatorScopeProperties scopes) {
        this.accounts = accounts;
        this.scopes = scopes;
    }

    @Override
    public CurrentActor currentActor() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AccountDetailsService.AccountPrincipal principal)) {
            throw new InsufficientAuthenticationException("Authentication required");
        }
        return actorFor(principal.accountId());
    }

    CurrentActor actorFor(Long accountId) {
        var grants = accounts.findIdentity(accountId, LocalDateTime.now(ZoneOffset.UTC));
        if (grants.isEmpty()) {
            throw new InsufficientAuthenticationException("Account unavailable");
        }
        var account = grants.get(0);
        var scope = "STAFF".equals(account.accountType()) ? scopes.operatorScopes().get(accountId) : null;
        return new CurrentActor(accountId, account.memberUserId(), account.fleetId(),
                grants.stream().map(AccountMapper.IdentityGrant::role).filter(Objects::nonNull).distinct().toList(),
                grants.stream().map(AccountMapper.IdentityGrant::permission).filter(Objects::nonNull).distinct().toList(),
                scope != null && scope.allOperators(), scope == null ? List.of() : scope.operatorIds());
    }

    @Override
    public void requirePermission(CurrentActor actor, String permission, Long operatorId) {
        if (actor == null) {
            throw new InsufficientAuthenticationException("Authentication required");
        }
        if (!actor.permissions().contains(permission)
                || (operatorId != null && !actor.allOperators() && !actor.operatorIds().contains(operatorId))) {
            throw new AccessDeniedException("Permission or operator scope denied");
        }
    }
}
