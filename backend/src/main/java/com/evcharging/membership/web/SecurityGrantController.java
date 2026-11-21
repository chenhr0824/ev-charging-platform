package com.evcharging.membership.web;

import com.evcharging.common.ApiResponse;
import com.evcharging.membership.dto.PageResult;
import com.evcharging.membership.dto.SecurityGrantViews;
import com.evcharging.membership.service.SecurityGrantService;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class SecurityGrantController {
    private final IdentityFacade identity;
    private final SecurityGrantService service;

    public SecurityGrantController(IdentityFacade identity, SecurityGrantService service) {
        this.identity = identity;
        this.service = service;
    }

    @GetMapping("/roles")
    ApiResponse<PageResult<SecurityGrantViews.Role>> roles(@RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "page", "pageSize");
        var page = MembershipWeb.page(query);
        return ok(service.roles(identity.currentActor(), page.page(), page.pageSize(), page.offset()));
    }

    @GetMapping("/permissions")
    ApiResponse<PageResult<SecurityGrantViews.Permission>> permissions(@RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "page", "pageSize");
        var page = MembershipWeb.page(query);
        return ok(service.permissions(identity.currentActor(), page.page(), page.pageSize(), page.offset()));
    }

    @GetMapping("/accounts")
    ApiResponse<PageResult<SecurityGrantViews.Account>> accounts(@RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "page", "pageSize");
        var page = MembershipWeb.page(query);
        return ok(service.accounts(identity.currentActor(), page.page(), page.pageSize(), page.offset()));
    }

    @GetMapping("/accounts/{accountId}/roles")
    ApiResponse<SecurityGrantViews.AccountRoles> accountRoles(@PathVariable Long accountId) {
        return ok(service.accountRoles(identity.currentActor(), accountId));
    }

    @GetMapping("/roles/{roleId}/permissions")
    ApiResponse<SecurityGrantViews.RolePermissions> rolePermissions(@PathVariable Long roleId) {
        return ok(service.rolePermissions(identity.currentActor(), roleId));
    }

    @PatchMapping("/accounts/{accountId}/roles")
    ApiResponse<SecurityGrantViews.AccountRoles> accountRoles(@PathVariable Long accountId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "roleIds", "expectedRoleIds");
        return ok(service.setAccountRoles(identity.currentActor(), accountId, MembershipWeb.ids(body, "roleIds", 1000),
                body.has("expectedRoleIds") ? MembershipWeb.ids(body, "expectedRoleIds", 1000) : null));
    }

    @PatchMapping("/roles/{roleId}/permissions")
    ApiResponse<SecurityGrantViews.RolePermissions> rolePermissions(@PathVariable Long roleId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "permissionIds", "expectedPermissionIds");
        return ok(service.setRolePermissions(identity.currentActor(), roleId, MembershipWeb.ids(body, "permissionIds", 1000),
                body.has("expectedPermissionIds") ? MembershipWeb.ids(body, "expectedPermissionIds", 1000) : null));
    }

    private static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>("OK", "成功", data);
    }
}
