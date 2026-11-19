package com.evcharging.security;

import java.util.Set;

/**
 * 服务端会话身份。字段口径见 docs/shared/业务接口规范.md 2.2。
 * accountId 是登录账号；memberUserId 是会员 ID；fleetId 是车队 ID。
 */
public record CurrentActor(
        Long accountId,
        Long memberUserId,
        Long fleetId,
        Set<String> roles,
        Set<String> permissions,
        boolean allOperators,
        Set<Long> operatorIds) {

    public boolean hasPermission(String permission) {
        return permissions != null && permissions.contains(permission);
    }

    public boolean isOwner() {
        return hasPermission("orders:self") && !hasPermission("billing:manage");
    }
}
