package com.evcharging.membership.service;

import com.evcharging.common.BusinessException;
import com.evcharging.membership.dto.PageResult;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.dto.SecurityGrantViews;
import com.evcharging.membership.mapper.SecurityGrantMapper;
import com.evcharging.membership.service.facade.IdentityFacade;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Service
public class SecurityGrantService {
    private final SecurityGrantMapper mapper;
    private final IdentityFacade identity;

    public SecurityGrantService(SecurityGrantMapper mapper, IdentityFacade identity) {
        this.mapper = mapper;
        this.identity = identity;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<SecurityGrantViews.Role> roles(CurrentActor actor, int page, int size, long offset) {
        requireManager(actor);
        return new PageResult<>(mapper.roles(offset, size), mapper.roleCount(), page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<SecurityGrantViews.Permission> permissions(CurrentActor actor, int page, int size, long offset) {
        requireManager(actor);
        return new PageResult<>(mapper.permissions(offset, size), mapper.permissionCount(), page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<SecurityGrantViews.Account> accounts(CurrentActor actor, int page, int size, long offset) {
        requireManager(actor);
        return new PageResult<>(mapper.accounts(offset, size), mapper.accountCount(), page, size);
    }

    @Transactional(readOnly = true)
    public SecurityGrantViews.AccountRoles accountRoles(CurrentActor actor, Long accountId) {
        requireManager(actor);
        if (accountId == null || accountId <= 0 || mapper.accountExists(accountId) == 0) throw BusinessException.notFound("账号不存在");
        return new SecurityGrantViews.AccountRoles(accountId, mapper.roleIds(accountId));
    }

    @Transactional(readOnly = true)
    public SecurityGrantViews.RolePermissions rolePermissions(CurrentActor actor, Long roleId) {
        requireManager(actor);
        if (roleId == null || roleId <= 0 || mapper.roleExists(roleId) == 0) throw BusinessException.notFound("角色不存在");
        return new SecurityGrantViews.RolePermissions(roleId, mapper.permissionIds(roleId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SecurityGrantViews.AccountRoles setAccountRoles(CurrentActor actor, Long accountId, List<Long> roleIds, List<Long> expected) {
        var desired = sortedIds(roleIds);
        lockAndRecheck(actor);
        var existingRoles = mapper.lockRoles().stream().map(SecurityGrantMapper.RoleRow::id).collect(Collectors.toSet());
        if (!existingRoles.containsAll(desired)) {
            throw BusinessException.notFound("角色不存在");
        }
        if (accountId == null || accountId <= 0) {
            throw BusinessException.invalid("accountId 无效");
        }
        if (mapper.lockAccount(accountId) == null) {
            throw BusinessException.notFound("账号不存在");
        }
        var current = new TreeSet<>(mapper.roleIds(accountId));
        if (expected != null && !current.equals(sortedIds(expected))) throw BusinessException.conflict("VERSION_CONFLICT", "账号角色已变化，请刷新后重试");
        var removed = difference(current, desired);
        var added = difference(desired, current);
        if (!removed.isEmpty()) mapper.removeAccountRoles(accountId, removed);
        if (!added.isEmpty()) mapper.addAccountRoles(accountId, added);
        return new SecurityGrantViews.AccountRoles(accountId, List.copyOf(desired));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SecurityGrantViews.RolePermissions setRolePermissions(CurrentActor actor, Long roleId, List<Long> permissionIds, List<Long> expected) {
        var desired = sortedIds(permissionIds);
        lockAndRecheck(actor);
        var roles = mapper.lockRoles();
        if (roleId == null || roleId <= 0) {
            throw BusinessException.invalid("roleId 无效");
        }
        if (roles.stream().noneMatch(row -> roleId.equals(row.id()))) {
            throw BusinessException.notFound("角色不存在");
        }
        if (!desired.isEmpty() && mapper.lockPermissions(List.copyOf(desired)).size() != desired.size()) {
            throw BusinessException.notFound("权限不存在");
        }
        var current = new TreeSet<>(mapper.permissionIds(roleId));
        if (expected != null && !current.equals(sortedIds(expected))) throw BusinessException.conflict("VERSION_CONFLICT", "角色权限已变化，请刷新后重试");
        var removed = difference(current, desired);
        var added = difference(desired, current);
        if (!removed.isEmpty()) mapper.removeRolePermissions(roleId, removed);
        if (!added.isEmpty()) mapper.addRolePermissions(roleId, added);
        return new SecurityGrantViews.RolePermissions(roleId, List.copyOf(desired));
    }

    private void lockAndRecheck(CurrentActor actor) {
        requireManager(actor);
        // Both authorization mutations serialize here, then re-read the current session's grants.
        if (mapper.lockCatalog() == null) {
            throw BusinessException.conflict("STATE_CONFLICT", "授权目录未初始化");
        }
        var current = identity.currentActor();
        if (!Objects.equals(current.accountId(), actor.accountId())) {
            throw new org.springframework.security.access.AccessDeniedException("Account changed");
        }
        requireManager(current);
    }

    private void requireManager(CurrentActor actor) {
        identity.requirePermission(actor, "security:manage", null);
    }

    private static TreeSet<Long> sortedIds(List<Long> ids) {
        if (ids == null || ids.size() > 1000) {
            throw BusinessException.invalid("授权 ID 数组无效");
        }
        var result = new TreeSet<Long>();
        for (var id : ids) {
            if (id == null || id <= 0 || !result.add(id)) {
                throw BusinessException.invalid("授权 ID 必须有效且不能重复");
            }
        }
        return result;
    }

    private static List<Long> difference(Set<Long> left, Set<Long> right) {
        return left.stream().filter(id -> !right.contains(id)).sorted().toList();
    }
}
