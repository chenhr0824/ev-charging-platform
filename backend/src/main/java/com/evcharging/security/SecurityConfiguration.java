package com.evcharging.security;

import com.evcharging.common.ApiResponse;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Configuration
@EnableConfigurationProperties(OperatorScopeProperties.class)
public class SecurityConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(SecurityConfiguration.class);

    @Bean
    AuthenticationManager authenticationManager(AccountDetailsService accounts) {
        var provider = new DaoAuthenticationProvider(accounts);
        provider.setPasswordEncoder(new BCryptPasswordEncoder());
        return new ProviderManager(provider);
    }

    @Bean
    HttpSessionSecurityContextRepository securityContextRepository() {
        var repository = new HttpSessionSecurityContextRepository();
        repository.setDisableUrlRewriting(true);
        return repository;
    }

    @Bean
    HttpSessionCsrfTokenRepository csrfTokenRepository() {
        return new HttpSessionCsrfTokenRepository();
    }

    @Bean
    SessionAuthenticationStrategy authSessionStrategy(HttpSessionCsrfTokenRepository csrfTokens) {
        return new CompositeSessionAuthenticationStrategy(List.of(new ChangeSessionIdAuthenticationStrategy(),
                new CsrfAuthenticationStrategy(csrfTokens)));
    }

    @Bean
    SecurityFilterChain applicationSecurity(HttpSecurity http, ObjectMapper json, IdentityFacade identity,
                                            HttpSessionSecurityContextRepository securityContexts,
                                            HttpSessionCsrfTokenRepository csrfTokens) throws Exception {
        return http
                .securityContext(context -> context.securityContextRepository(securityContexts))
                .requestCache(cache -> cache.disable())
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokens))
                .authorizeHttpRequests(rules -> rules
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health", "/api/auth/csrf", "/", "/index.html", "/assets/**")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/register").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/me").authenticated()
                        .requestMatchers("/api/test/**").denyAll()
                        .requestMatchers("/api/**").access((authentication, context) -> {
                            try {
                                identity.currentActor();
                                return new AuthorizationDecision(true);
                            } catch (DataAccessException failure) {
                                throw new AuthenticationServiceException("Unable to verify account", failure);
                            }
                        })
                        .requestMatchers(SecurityConfiguration::isSpaNavigation).permitAll()
                        .anyRequest().denyAll())
                .logout(logout -> logout.logoutUrl("/api/auth/logout").deleteCookies("JSESSIONID")
                        .logoutSuccessHandler((request, response, authentication) ->
                                writeResponse(json, response, 200, "OK", "成功")))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> {
                            if (error instanceof AuthenticationServiceException) {
                                LOG.error("Account verification failed", error);
                                writeResponse(json, response, 500, "INTERNAL_ERROR", "暂时无法验证会话");
                            } else {
                                writeResponse(json, response, 401, "UNAUTHENTICATED", "请先登录");
                            }
                        })
                        .accessDeniedHandler((request, response, error) -> {
                            if (error instanceof CsrfException) {
                                writeResponse(json, response, 403, "CSRF_INVALID", "请刷新安全令牌后重试");
                            } else {
                                writeResponse(json, response, 403, "FORBIDDEN", "权限不足");
                            }
                        }))
                .addFilterAfter(new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                                    FilterChain chain) throws ServletException, IOException {
                        if (isSpaNavigation(request) && !"/".equals(request.getServletPath())) {
                            request.getRequestDispatcher("/index.html").forward(request, response);
                        } else {
                            chain.doFilter(request, response);
                        }
                    }
                }, AuthorizationFilter.class)
                .build();
    }

    private static boolean isSpaNavigation(HttpServletRequest request) {
        String path = request.getServletPath();
        String accept = request.getHeader("Accept");
        return "GET".equals(request.getMethod()) && request.getDispatcherType() == DispatcherType.REQUEST
                && accept != null && accept.contains(MediaType.TEXT_HTML_VALUE)
                && !path.equals("/api") && !path.startsWith("/api/")
                && !path.equals("/assets") && !path.startsWith("/assets/") && !path.contains(".");
    }

    private static void writeResponse(ObjectMapper json, HttpServletResponse response,
                                      int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        json.writeValue(response.getWriter(), new ApiResponse<>(code, message, null));
    }
}
