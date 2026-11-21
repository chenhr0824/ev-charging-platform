package com.evcharging.membership.mapper;

import com.evcharging.membership.dto.SecurityGrantViews;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface SecurityGrantMapper {
    List<SecurityGrantViews.Role> roles(@Param("offset") long offset, @Param("limit") int limit);

    long roleCount();

    List<SecurityGrantViews.Permission> permissions(@Param("offset") long offset, @Param("limit") int limit);

    long permissionCount();

    List<SecurityGrantViews.Account> accounts(@Param("offset") long offset, @Param("limit") int limit);

    long accountCount();

    int roleExists(@Param("roleId") Long roleId);

    int accountExists(@Param("accountId") Long accountId);

    Long lockCatalog();

    List<RoleRow> lockRoles();

    AccountRow lockAccount(@Param("accountId") Long accountId);

    List<PermissionRow> lockPermissions(@Param("ids") List<Long> ids);

    List<Long> roleIds(@Param("accountId") Long accountId);

    List<Long> permissionIds(@Param("roleId") Long roleId);

    List<Long> accountIds(@Param("roleId") Long roleId);

    List<GrantRow> effectiveGrants();

    int removeAccountRoles(@Param("accountId") Long accountId, @Param("ids") List<Long> ids);

    int addAccountRoles(@Param("accountId") Long accountId, @Param("ids") List<Long> ids);

    int removeRolePermissions(@Param("roleId") Long roleId, @Param("ids") List<Long> ids);

    int addRolePermissions(@Param("roleId") Long roleId, @Param("ids") List<Long> ids);

    record RoleRow(Long id, String roleCode, String status) {
    }

    record AccountRow(Long id, String accountType, String status, LocalDateTime lockedUntil) {
    }

    record PermissionRow(Long id, String permissionCode) {
    }

    record GrantRow(Long roleId, String roleCode, String permissionCode) {
    }
}
