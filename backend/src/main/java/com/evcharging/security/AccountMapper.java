package com.evcharging.security;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AccountMapper {
    AccountRow findByUsername(@Param("username") String username);

    AccountRow findByUsernameForUpdate(@Param("username") String username);

    List<IdentityGrant> findIdentity(@Param("accountId") Long accountId, @Param("now") LocalDateTime now);

    void updateFailure(@Param("accountId") Long accountId, @Param("count") int count,
                       @Param("lockedUntil") LocalDateTime lockedUntil);

    int updateSuccess(@Param("accountId") Long accountId, @Param("now") LocalDateTime now);

    record AccountRow(Long id, String username, String passwordHash, String status,
                      int failedLoginCount, LocalDateTime lockedUntil) {
        boolean canAttemptLogin(LocalDateTime now) {
            return "ACTIVE".equals(status) && (lockedUntil == null || !lockedUntil.isAfter(now));
        }
    }

    record IdentityGrant(String accountType, Long memberUserId, Long fleetId, String role, String permission) {
    }

}
