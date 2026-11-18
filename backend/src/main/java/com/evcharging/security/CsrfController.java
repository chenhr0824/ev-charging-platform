package com.evcharging.security;

import com.evcharging.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 匿名 CSRF 令牌入口，对应 docs/shared/业务接口规范.md 中 D 的 GET /api/auth/csrf。
 * D 实现正式登录后可保留本入口或迁移到 membership 模块。
 */
@RestController
public class CsrfController {
    private final CsrfTokenRepository repository;

    public CsrfController(CsrfTokenRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/api/auth/csrf")
    public ApiResponse<CsrfTokenView> csrf(HttpServletRequest request, HttpServletResponse response) {
        CsrfToken token = repository.loadToken(request);
        if (token == null) {
            token = repository.generateToken(request);
            repository.saveToken(token, request, response);
        }
        return new ApiResponse<>("OK", "成功",
                new CsrfTokenView(token.getToken(), token.getHeaderName(), token.getParameterName()));
    }

    public record CsrfTokenView(String token, String headerName, String parameterName) {
    }
}
