package com.evcharging.assets.security;

import java.security.Principal;
import java.util.Set;
import com.evcharging.assets.service.AssetException;

public record AssetActor(Long accountId, Set<String> roles, Set<String> permissions,
                         boolean allOperators, Set<Long> operatorIds) implements Principal {
    public AssetActor {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
        operatorIds = operatorIds == null ? Set.of() : Set.copyOf(operatorIds);
    }
    @Override public String getName() { return accountId == null ? "" : accountId.toString(); }
    public boolean publicReader() { return roles.contains("OWNER") || roles.contains("FLEET"); }
    public void requireOperator(long operatorId) {
        if (!allOperators && !operatorIds.contains(operatorId)) {
            throw new AssetException(403, "FORBIDDEN", "超出运营商授权范围");
        }
    }
    public void require(String permission, Long operatorId) {
        if (accountId == null || accountId <= 0) throw new AssetException(401, "UNAUTHENTICATED", "请先登录");
        if (!permissions.contains(permission)) throw new AssetException(403, "FORBIDDEN", "缺少操作权限");
        if (operatorId != null && !(permission.equals("assets:read") && publicReader())) requireOperator(operatorId);
    }
}
