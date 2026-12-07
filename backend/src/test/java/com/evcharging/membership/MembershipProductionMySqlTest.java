package com.evcharging.membership;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Uses the normal profile so the default production setting is actually exercised. */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "EV_TEST_MYSQL_URL", matches = ".+")
class MembershipProductionMySqlTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("EV_TEST_MYSQL_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("EV_TEST_MYSQL_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("EV_TEST_MYSQL_PASSWORD"));
    }

    @Test
    void rechargeIsDisabledWithoutDemoProfile() throws Exception {
        var expectedDir = System.getenv("EV_TEST_MYSQL_DATADIR");
        var expectedUuid = System.getenv("EV_TEST_MYSQL_UUID");
        assertNotNull(expectedDir);
        assertNotNull(expectedUuid);
        assertTrue(System.getenv("EV_TEST_MYSQL_URL").startsWith("jdbc:mysql://127.0.0.1:"));
        assertEquals(expectedDir.replace('/', '\\').replaceAll("\\\\+$", "").toLowerCase(),
                jdbc.queryForObject("SELECT @@datadir", String.class).replace('/', '\\').replaceAll("\\\\+$", "").toLowerCase());
        assertEquals(expectedUuid, jdbc.queryForObject("SELECT @@server_uuid", String.class));
        String version = jdbc.queryForObject("SELECT @@version", String.class).split("-", 2)[0];
        assertTrue(version.startsWith("8.0.") || version.startsWith("8.4."),
                "需要 MySQL 8.0.x 或 8.4.x，实际版本为 " + version);
        assertEquals("ev_charging", jdbc.queryForObject("SELECT DATABASE()", String.class));

        var initial = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) initial.getRequest().getSession(false);
        var token = json.readTree(initial.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data").path("token").asText();
        var login = mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN", token)
                .contentType("application/json").content(json.writeValueAsString(Map.of("username", "demo_owner_01", "password", "Demo123!"))))
                .andExpect(status().isOk()).andReturn();
        session = (MockHttpSession) login.getRequest().getSession(false);
        var renewed = mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
        token = json.readTree(renewed.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data").path("token").asText();
        var before = jdbc.queryForObject("SELECT balance FROM member_account WHERE user_id=1", java.math.BigDecimal.class);
        mvc.perform(post("/api/me/wallet/recharges").session(session).header("X-CSRF-TOKEN", token)
                .contentType("application/json").content("{\"idempotencyKey\":\"production-disabled-test\",\"amount\":\"1.00\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertEquals(0, before.compareTo(jdbc.queryForObject("SELECT balance FROM member_account WHERE user_id=1", java.math.BigDecimal.class)));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM account_transaction WHERE idempotency_key='production-disabled-test'", Long.class));
    }
}
