package com.evcharging.security;

import com.evcharging.membership.service.facade.IdentityFacade;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:auth;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.hikari.connection-init-sql=SET TIME ZONE '+00:00'"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@Import(AuthIntegrationTest.PermissionProbe.class)
@Sql("/membership-auth.sql")
class AuthIntegrationTest {
    private static final String PASSWORD = "Demo123!";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper json;

    @BeforeEach
    void setPasswordHashes() {
        String hash = new BCryptPasswordEncoder().encode(PASSWORD);
        jdbc.update("UPDATE sys_account SET password_hash = ?", hash);
    }

    @Test
    void loginRotatesSessionAndCsrfAndLogoutInvalidatesSession() throws Exception {
        var sessionAndToken = csrf();
        String originalSessionId = sessionAndToken.session().getId();

        login(sessionAndToken, "demo_owner_01", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").isString())
                .andExpect(jsonPath("$.data.accountId").value("1"))
                .andExpect(jsonPath("$.data.memberUserId").value("101"))
                .andExpect(jsonPath("$.data.fleetId").value(nullValue()))
                .andExpect(jsonPath("$.data.roles[0]").value("OWNER"))
                .andExpect(jsonPath("$.data.permissions").isArray())
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist());
        assertNotEquals(originalSessionId, sessionAndToken.session().getId());

        mvc.perform(post("/api/auth/logout").session(sessionAndToken.session())
                        .header(sessionAndToken.header(), sessionAndToken.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        var refreshed = csrf(sessionAndToken.session());
        assertNotEquals(sessionAndToken.token(), refreshed.token());
        mvc.perform(get("/api/me").session(refreshed.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.accountId").value("1"));
        mvc.perform(post("/api/auth/logout").session(refreshed.session())
                        .header(refreshed.header(), refreshed.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("OK"));
        assertTrue(refreshed.session().isInvalid());
        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void settlementOnlyAccountCannotReadBillingWithItsMembershipSession() throws Exception {
        var token = csrf();
        login(token, "demo_staff_02", PASSWORD).andExpect(status().isOk());
        mvc.perform(get("/api/billing/summary").session(token.session())
                        .param("from", "2026-10-01T00:00:00Z")
                        .param("to", "2026-11-01T00:00:00Z"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void failedLoginIsGenericAndLocksAfterFiveAttempts() throws Exception {
        var sessionAndToken = csrf();
        for (int attempt = 0; attempt < 5; attempt++) {
            login(sessionAndToken, "demo_owner_01", "wrong")
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_FAILED"));
        }
        assertEquals(5, jdbc.queryForObject("SELECT failed_login_count FROM sys_account WHERE id=1", Integer.class));
        var now = LocalDateTime.now(ZoneOffset.UTC);
        var lockedUntil = jdbc.queryForObject("SELECT locked_until FROM sys_account WHERE id=1", LocalDateTime.class);
        assertTrue(lockedUntil.isAfter(now.plusMinutes(14)) && !lockedUntil.isAfter(now.plusMinutes(15)));
        login(sessionAndToken, "demo_owner_01", PASSWORD)
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_FAILED"));
        jdbc.update("UPDATE sys_account SET locked_until=? WHERE id=1", now.minusMinutes(1));
        login(sessionAndToken, "demo_owner_01", "wrong")
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_FAILED"));
        assertEquals(5, jdbc.queryForObject("SELECT failed_login_count FROM sys_account WHERE id=1", Integer.class));
        assertTrue(jdbc.queryForObject("SELECT locked_until FROM sys_account WHERE id=1", LocalDateTime.class)
                .isAfter(LocalDateTime.now(ZoneOffset.UTC)));
        jdbc.update("UPDATE sys_account SET locked_until=? WHERE id=1", now.minusMinutes(1));
        login(sessionAndToken, "demo_owner_01", PASSWORD).andExpect(status().isOk());
        assertEquals(0, jdbc.queryForObject("SELECT failed_login_count FROM sys_account WHERE id=1", Integer.class));
        assertNotNull(jdbc.queryForObject("SELECT last_login_at FROM sys_account WHERE id=1", LocalDateTime.class));
    }

    @Test
    void accountAndRoleChangesTakeEffectOnExistingSession() throws Exception {
        var sessionAndToken = csrf();
        login(sessionAndToken, "demo_staff_02", PASSWORD).andExpect(status().isOk());
        mvc.perform(get("/api/me").session(sessionAndToken.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value("42"))
                .andExpect(jsonPath("$.data.allOperators").value(false))
                .andExpect(jsonPath("$.data.operatorIds", contains("1")))
                .andExpect(jsonPath("$.data.permissions", contains("settlement:confirm-operator")));
        mvc.perform(get("/api/integration/auth/operator/1").session(sessionAndToken.session()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/integration/auth/operator/2").session(sessionAndToken.session()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));

        jdbc.update("UPDATE sys_role SET status='DISABLED' WHERE id=3");
        mvc.perform(get("/api/me").session(sessionAndToken.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.permissions").isEmpty());
        mvc.perform(get("/api/integration/auth/operator/1").session(sessionAndToken.session()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));

        jdbc.update("UPDATE sys_account SET status='DISABLED' WHERE id=42");
        mvc.perform(get("/api/integration/auth/operator/1").session(sessionAndToken.session()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/me").session(sessionAndToken.session()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void inactiveAccountsAndUnknownLoginFieldsAreRejected() throws Exception {
        var sessionAndToken = csrf();
        for (String username : new String[]{"missing", "disabled", "locked"}) {
            login(sessionAndToken, username, PASSWORD)
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_FAILED"));
        }
        mvc.perform(post("/api/auth/login").session(sessionAndToken.session())
                        .header(sessionAndToken.header(), sessionAndToken.token())
                        .contentType("application/json")
                        .content("{\"username\":\"demo_owner_01\",\"password\":\"" + PASSWORD + "\",\"accountId\":\"42\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private ResultActions login(SessionAndToken token, String username, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").session(token.session()).header(token.header(), token.token())
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of("username", username, "password", password))));
    }

    private SessionAndToken csrf() throws Exception {
        return csrf(null);
    }

    private SessionAndToken csrf(MockHttpSession session) throws Exception {
        var request = get("/api/auth/csrf");
        if (session != null) {
            request.session(session);
        }
        MvcResult result = mvc.perform(request)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.headerName").value("X-CSRF-TOKEN"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn();
        var payload = json.readTree(result.getResponse().getContentAsString()).path("data");
        return new SessionAndToken((MockHttpSession) result.getRequest().getSession(false),
                payload.path("token").asText(), payload.path("headerName").asText());
    }

    private record SessionAndToken(MockHttpSession session, String token, String header) {
    }

    @TestComponent
    @RestController
    static class PermissionProbe {
        private final IdentityFacade identity;

        PermissionProbe(IdentityFacade identity) {
            this.identity = identity;
        }

        @GetMapping("/api/integration/auth/operator/{operatorId}")
        void confirmForOperator(@PathVariable Long operatorId) {
            identity.requirePermission(identity.currentActor(), "settlement:confirm-operator", operatorId);
        }
    }
}
