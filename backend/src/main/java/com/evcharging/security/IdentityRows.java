package com.evcharging.security;

import java.time.LocalDateTime;

/**
 * 登录账号、会员和车队的最小只读查询。D 模块实现正式 IdentityFacade 后，
 * 这些查询由 D 接管；当前仅用于本地演示身份适配器。
 */
public class IdentityRows {

    public static class AccountRow {
        public Long id;
        public String username;
        public String accountType;
        public String status;
    }

    public static class MemberRow {
        public Long id;
        public Long accountId;
        public Long fleetId;
        public String status;
    }

    public static class FleetRow {
        public Long id;
        public Long accountId;
        public String status;
    }

    public static class SessionRow {
        public Long accountId;
        public String username;
        public String accountType;
        public String accountStatus;
        public Long memberUserId;
        public String memberStatus;
        public Long fleetId;
        public String fleetStatus;
        public LocalDateTime lastLoginAt;
    }
}
