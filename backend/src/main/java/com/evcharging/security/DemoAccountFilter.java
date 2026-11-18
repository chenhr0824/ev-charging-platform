package com.evcharging.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 临时本地演示身份：仅当设置 app.demo.account-id（或环境变量 APP_DEMO_ACCOUNT_ID）时启用，
 * 服务端从 sys_account / member_user / fleet 读取身份，不接受前端传入的用户 ID。
 *
 * D 模块的 Session 登录与 RBAC 落地后，应移除本过滤器并改用 IdentityFacade。
 * 默认关闭，不影响正常 401 行为。
 */
@Component
@ConditionalOnProperty(prefix = "app.demo", name = "account-id")
public class DemoAccountFilter extends OncePerRequestFilter {
    private static final Map<String, Set<String>> PERMISSIONS_BY_TYPE = Map.of(
            "OWNER", Set.of("orders:self", "assets:read", "membership:self", "invoice:self"),
            "FLEET", Set.of("orders:self", "assets:read", "membership:self", "fleet:manage"),
            "STAFF", Set.of("billing:manage", "assets:read", "assets:write", "assets:review",
                    "monitoring:read", "monitoring:manage", "settlement:read", "settlement:prepare",
                    "invoice:manage", "security:manage"));

    private final IdentityQueryMapper mapper;
    private final long demoAccountId;

    public DemoAccountFilter(IdentityQueryMapper mapper,
                             @Value("${app.demo.account-id}") long demoAccountId) {
        this.mapper = mapper;
        this.demoAccountId = demoAccountId;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                IdentityRows.SessionRow row = mapper.selectSession(demoAccountId);
                if (row != null && "ACTIVE".equals(row.accountStatus)) {
                    CurrentActor actor = toActor(row);
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(actor, null,
                                    actor.permissions().stream()
                                            .map(p -> new SimpleGrantedAuthority(p)).toList());
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            } catch (RuntimeException ignored) {
                // 数据库不可用时保持匿名，由健康检查接口报告连接状态。
            }
        }
        filterChain.doFilter(request, response);
    }

    private CurrentActor toActor(IdentityRows.SessionRow row) {
        Set<String> permissions = PERMISSIONS_BY_TYPE.getOrDefault(row.accountType, Set.of("assets:read"));
        Set<String> roles = Set.of(row.accountType);
        boolean allOperators = "STAFF".equals(row.accountType);
        return new CurrentActor(row.accountId, row.memberUserId, row.fleetId,
                roles, permissions, allOperators, Set.of());
    }
}
