package com.evcharging.membership.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.util.List;

public final class SecurityGrantViews {
    private SecurityGrantViews() {
    }

    public record Account(@JsonSerialize(using = ToStringSerializer.class) Long id,
                          String username, String accountType, String status) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Role(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String roleCode, String roleName, String description, String status) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Permission(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String permissionCode, String permissionName, String resourceType,
            @JsonSerialize(using = ToStringSerializer.class) Long parentId,
            String routePath, String componentKey, int sortOrder, String httpMethod,
            String resourcePath, String description) {
    }

    public record AccountRoles(
            @JsonSerialize(using = ToStringSerializer.class) Long accountId,
            @JsonSerialize(contentUsing = ToStringSerializer.class) List<Long> roleIds) {
    }

    public record RolePermissions(
            @JsonSerialize(using = ToStringSerializer.class) Long roleId,
            @JsonSerialize(contentUsing = ToStringSerializer.class) List<Long> permissionIds) {
    }
}
