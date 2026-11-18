package com.evcharging.security;

import com.evcharging.common.ApiResponse;
import com.evcharging.membership.dto.CurrentActor;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

@RestController
class AuthController {
    private static final Logger LOG = LoggerFactory.getLogger(AuthController.class);

    private final AuthenticationManager authenticationManager;
    private final SessionAuthenticationStrategy sessionStrategy;
    private final HttpSessionSecurityContextRepository securityContexts;
    private final AccountDetailsService accounts;
    private final AccountIdentityService identity;

    AuthController(AuthenticationManager authenticationManager, SessionAuthenticationStrategy sessionStrategy,
                   HttpSessionSecurityContextRepository securityContexts, AccountDetailsService accounts,
                   AccountIdentityService identity) {
        this.authenticationManager = authenticationManager;
        this.sessionStrategy = sessionStrategy;
        this.securityContexts = securityContexts;
        this.accounts = accounts;
        this.identity = identity;
    }

    @GetMapping("/api/auth/csrf")
    ResponseEntity<ApiResponse<CsrfPayload>> csrf(CsrfToken token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                new ApiResponse<>("OK", "成功", new CsrfPayload(token.getToken(), token.getHeaderName(),
                        token.getParameterName())));
    }

    @PostMapping(path = "/api/auth/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ApiResponse<CurrentActor>> login(@Valid @RequestBody LoginRequest login,
                                                    HttpServletRequest request, HttpServletResponse response) {
        if (login.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "用户名或密码格式无效");
        }

        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(login.username(), login.password()));
        } catch (BadCredentialsException failure) {
            accounts.recordFailure(login.username());
            return loginFailed();
        } catch (AccountStatusException failure) {
            return loginFailed();
        }

        var principal = (AccountDetailsService.AccountPrincipal) authentication.getPrincipal();
        if (!accounts.recordSuccess(principal.accountId())) {
            return loginFailed();
        }
        CurrentActor actor;
        try {
            actor = identity.actorFor(principal.accountId());
        } catch (InsufficientAuthenticationException failure) {
            return loginFailed();
        }

        sessionStrategy.onAuthentication(authentication, request, response);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContexts.saveContext(context, request, response);
        return ResponseEntity.ok(new ApiResponse<>("OK", "成功", actor));
    }

    @GetMapping("/api/me")
    ApiResponse<CurrentActor> me() {
        return new ApiResponse<>("OK", "成功", identity.currentActor());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    ResponseEntity<ApiResponse<CurrentActor>> validationError() {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "用户名或密码格式无效");
    }

    @ExceptionHandler(InsufficientAuthenticationException.class)
    ResponseEntity<ApiResponse<CurrentActor>> unauthenticated() {
        return error(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先登录");
    }

    @ExceptionHandler({DataAccessException.class, AuthenticationServiceException.class})
    ResponseEntity<ApiResponse<CurrentActor>> serviceError(RuntimeException failure) {
        LOG.error("Account operation failed", failure);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "账号服务暂不可用");
    }

    private static ResponseEntity<ApiResponse<CurrentActor>> loginFailed() {
        return error(HttpStatus.UNAUTHORIZED, "LOGIN_FAILED", "用户名或密码错误，或账号暂不可用");
    }

    private static ResponseEntity<ApiResponse<CurrentActor>> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ApiResponse<>(code, message, null));
    }

    record LoginRequest(@NotBlank @Size(max = 50) String username, @NotBlank @Size(max = 72) String password) {
        @JsonAnySetter
        void rejectUnknown(String field, JsonNode value) {
            throw new IllegalArgumentException("Unexpected login field");
        }
    }

    record CsrfPayload(String token, String headerName, String parameterName) {
    }
}
