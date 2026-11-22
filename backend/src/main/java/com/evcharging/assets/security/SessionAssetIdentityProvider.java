package com.evcharging.assets.security;

import com.evcharging.assets.service.AssetException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

@Configuration
public class SessionAssetIdentityProvider {
    @Bean
    @ConditionalOnMissingBean(AssetIdentityProvider.class)
    AssetIdentityProvider assetIdentityProvider(com.evcharging.membership.service.facade.IdentityFacade identity) {
        return request -> {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || !authentication.isAuthenticated()
                    || authentication instanceof AnonymousAuthenticationToken) {
                throw new AssetException(401, "UNAUTHENTICATED", "请先登录");
            }
            if (authentication.getPrincipal() instanceof AssetActor actor) return actor;
            try {
                var current = identity.currentActor();
                return new AssetActor(current.accountId(), new java.util.HashSet<>(current.roles()),
                        new java.util.HashSet<>(current.permissions()), current.allOperators(),
                        new java.util.HashSet<>(current.operatorIds()));
            } catch (org.springframework.security.authentication.InsufficientAuthenticationException failure) {
                throw new AssetException(401, "UNAUTHENTICATED", "请先登录");
            } catch (org.springframework.security.access.AccessDeniedException failure) {
                throw new AssetException(403, "FORBIDDEN", "无权访问该资源");
            }
        };
    }
}
