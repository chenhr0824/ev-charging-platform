package com.evcharging.membership;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Mutates only an explicitly identified disposable MySQL 8.4 instance. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named = "EV_TEST_MYSQL_URL", matches = ".+")
class MembershipLifecycleMySqlTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    private final String tag = "D" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("EV_TEST_MYSQL_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("EV_TEST_MYSQL_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("EV_TEST_MYSQL_PASSWORD"));
    }

    @BeforeEach
    void requireDisposableDatabase() {
        String dir = System.getenv("EV_TEST_MYSQL_DATADIR"), uuid = System.getenv("EV_TEST_MYSQL_UUID");
        assertNotNull(dir); assertNotNull(uuid);
        assertTrue(System.getenv("EV_TEST_MYSQL_URL").startsWith("jdbc:mysql://127.0.0.1:"));
        assertEquals(normalize(dir), normalize(jdbc.queryForObject("SELECT @@datadir", String.class)));
        assertEquals(uuid, jdbc.queryForObject("SELECT @@server_uuid", String.class));
        assertEquals("ev_charging", jdbc.queryForObject("SELECT DATABASE()", String.class));
        assertTrue(jdbc.queryForObject("SELECT @@version", String.class).startsWith("8.4."));
    }

    @Test
    void registrationVerificationWelcomeAndReporting() throws Exception {
        var admin = login("demo_staff_04", "Demo123!");
        jdbc.update("UPDATE membership_welcome_config SET activity_id=NULL WHERE id=1");
        var anonymous = csrf(null);
        mvc.perform(post("/api/auth/register").session(anonymous.session()).contentType("application/json")
                .content("{\"username\":\"bad\",\"password\":\"password123\"}"))
                .andExpect(status().isForbidden());
        String username = tag + "owner";
        var registered = request(anonymous, "/api/auth/register", Map.of("username", username, "password", "Password123!"), 201);
        long userId = registered.path("userId").asLong();
        assertEquals(1L, count("SELECT COUNT(*) FROM member_account WHERE user_id=?", userId));
        var owner = login(username, "Password123!");
        String shortPhone = String.format("%07d", java.util.concurrent.ThreadLocalRandom.current().nextInt(1_000_000, 10_000_000));
        mvc.perform(patch("/api/me/profile").session(owner.session()).header("X-CSRF-TOKEN", owner.token())
                .contentType("application/json").content(json.writeValueAsString(Map.of("phone", shortPhone))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.phoneMask").value(shortPhone.substring(0, 2) + "****" + shortPhone.substring(5)));
        var verification = request(owner, "/api/me/verifications", Map.of("name", "测试姓名", "documentNumber", "123456789012345678"), 201);
        assertEquals("测**", verification.path("nameMask").asText());
        assertFalse(verification.toString().contains("123456789012345678"));
        String verificationId = verification.path("id").asText();
        request(owner, "/api/me/vehicle-bindings", Map.of("plateNo", "京" + tag.toUpperCase(), "model", "测试车", "batteryCapacityKwh", "80.00", "maxChargePowerKw", "100.00", "fastChargeSupported", true), 201);
        request(admin, "/api/verifications/" + verificationId + "/review", Map.of("decision", "VERIFIED"), 409);
        assertEquals("PENDING", jdbc.queryForObject("SELECT real_name_status FROM member_user WHERE id=?", String.class, userId));

        Instant now = Instant.now();
        var activity = request(admin, "/api/coupon-activities", Map.of("activityName", tag, "faceValue", "10.00", "thresholdAmount", "20.00",
                "validFrom", now.minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.MILLIS).toString(),
                "validTo", now.plusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.MILLIS).toString(), "totalQuota", 20), 201);
        String activityId = activity.path("id").asText();
        request(admin, "/api/coupon-activities/" + activityId + "/status", Map.of("status", "ACTIVE"), 200);
        long activityKey = Long.parseLong(activityId);
        jdbc.update("UPDATE coupon_activity SET valid_from=DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 5 MINUTE) WHERE id=?", activityKey);
        mvc.perform(patch("/api/welcome-activity").session(admin.session()).header("X-CSRF-TOKEN", admin.token())
                .contentType("application/json").content(json.writeValueAsString(Map.of("activityId", activityId)))).andExpect(status().isConflict());
        jdbc.update("UPDATE coupon_activity SET valid_from=DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 MINUTE), issued_count=total_quota WHERE id=?", activityKey);
        mvc.perform(patch("/api/welcome-activity").session(admin.session()).header("X-CSRF-TOKEN", admin.token())
                .contentType("application/json").content(json.writeValueAsString(Map.of("activityId", activityId)))).andExpect(status().isConflict());
        jdbc.update("UPDATE coupon_activity SET issued_count=0 WHERE id=?", activityKey);
        mvc.perform(patch("/api/welcome-activity").session(admin.session()).header("X-CSRF-TOKEN", admin.token())
                .contentType("application/json").content(json.writeValueAsString(Map.of("activityId", activityId)))).andExpect(status().isOk());
        request(admin, "/api/verifications/" + verificationId + "/review", Map.of("decision", "VERIFIED"), 200);
        request(admin, "/api/verifications/" + verificationId + "/review", Map.of("decision", "VERIFIED"), 200);
        assertEquals(1L, count("SELECT COUNT(*) FROM coupon_issue WHERE user_id=? AND activity_id=?", userId, Long.parseLong(activityId)));
        assertEquals("VERIFIED", jdbc.queryForObject("SELECT real_name_status FROM member_user WHERE id=?", String.class, userId));
        mvc.perform(get("/api/coupon-activities/" + activityId + "/targets").session(admin.session()).param("keyword", Long.toString(userId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/api/coupon-activities/" + activityId + "/targets").session(owner.session())).andExpect(status().isForbidden());
        var list = mvc.perform(get("/api/coupon-activities").session(admin.session()).param("pageSize", "100"))
                .andExpect(status().isOk()).andReturn();
        var seeded = findById(data(list.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("items"), "1");
        assertEquals(1, seeded.path("actualIssuedCount").asInt());
        assertEquals(1, seeded.path("redeemedCount").asInt());
        assertEquals(0, new java.math.BigDecimal("100.00").compareTo(new java.math.BigDecimal(seeded.path("redemptionRatePct").asText())));
        var found = findById(data(list.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("items"), activityId);
        assertEquals(1, found.path("actualIssuedCount").asInt()); assertEquals(0, found.path("redeemedCount").asInt());
        assertTrue(found.path("countConsistent").asBoolean());
        jdbc.update("UPDATE coupon_activity SET issued_count=2 WHERE id=?", Long.parseLong(activityId));
        list = mvc.perform(get("/api/coupon-activities").session(admin.session()).param("pageSize", "100")).andExpect(status().isOk()).andReturn();
        assertFalse(findById(data(list.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("items"), activityId).path("countConsistent").asBoolean());
        jdbc.update("UPDATE coupon_activity SET issued_count=1 WHERE id=?", Long.parseLong(activityId));
    }

    @Test
    void fleetLifecycleAndAtomicCards() throws Exception {
        var admin = login("demo_staff_04", "Demo123!");
        var manager = login("demo_fleet_01", "Demo123!");
        String fleetUsername = tag + "fleet";
        jdbc.update("INSERT INTO sys_account(username,password_hash,account_type,status) VALUES(?,?,'FLEET','ACTIVE')", fleetUsername, new BCryptPasswordEncoder().encode("Password123!"));
        Long fleetAccount = jdbc.queryForObject("SELECT id FROM sys_account WHERE username=?", Long.class, fleetUsername);
        jdbc.update("INSERT INTO sys_user_role(account_id,role_id) SELECT ?,id FROM sys_role WHERE role_code='FLEET'", fleetAccount);
        var newManager = login(fleetUsername, "Password123!");
        var newFleet = request(newManager, "/api/fleets", Map.of("fleetName", tag, "creditLimit", "500.00"), 201);
        String fleetId = newFleet.path("id").asText();
        mvc.perform(get("/api/fleets/" + fleetId).session(manager.session())).andExpect(status().isForbidden());
        String first = tag + "card1", second = tag + "card2";
        request(newManager, "/api/fleets/" + fleetId + "/cards", Map.of("members", List.of(
                Map.of("username", first, "password", "Password123!"), Map.of("username", "bad name", "password", "Password123!"))), 400);
        assertEquals(0L, count("SELECT COUNT(*) FROM sys_account WHERE username=?", first));
        var cards = request(newManager, "/api/fleets/" + fleetId + "/cards", Map.of("members", List.of(
                Map.of("username", first, "password", "Password123!"), Map.of("username", second, "password", "Password123!"))), 201);
        String driver1 = cards.path("userIds").get(0).asText(), driver2 = cards.path("userIds").get(1).asText();
        var bound = request(newManager, "/api/fleets/" + fleetId + "/members/" + driver1 + "/vehicles", Map.of("plateNo", "沪" + tag.toUpperCase(),
                "model", "测试车", "batteryCapacityKwh", "50.00", "maxChargePowerKw", "80.00", "fastChargeSupported", true), 201);
        String binding = bound.path("bindingId").asText(), vehicle = bound.path("id").asText();
        var moved = request(newManager, "/api/fleets/" + fleetId + "/members/" + driver1 + "/vehicles/" + binding + "/transfer", Map.of("targetUserId", driver2), 200);
        assertEquals(1L, count("SELECT COUNT(*) FROM vehicle_binding WHERE vehicle_id=? AND user_id=? AND status='ACTIVE'", Long.parseLong(vehicle), Long.parseLong(driver2)));
        String orderNo = tag + "order";
        jdbc.update("INSERT INTO charging_order(order_no,user_id,vehicle_id,gun_id,station_id_snapshot,operator_id_snapshot,fleet_id_snapshot,quota_period_start,start_time,status,total_amount,discount_amount,payable_amount) VALUES(?,?,?,1,1,1,?,CURRENT_DATE,UTC_TIMESTAMP(3),'CHARGING',0,0,0)", orderNo, Long.parseLong(driver2), Long.parseLong(vehicle), Long.parseLong(fleetId));
        request(newManager, "/api/fleets/" + fleetId + "/members/" + driver2 + "/vehicles/" + moved.path("bindingId").asText() + "/transfer", Map.of("targetUserId", driver1), 409);
        request(newManager, "/api/fleets/" + fleetId + "/members/" + driver2 + "/remove", Map.of(), 409);
        jdbc.update("UPDATE charging_order SET status='CANCELLED',end_time=UTC_TIMESTAMP(3) WHERE order_no=?", orderNo);
        request(admin, "/api/fleets/" + fleetId + "/members/" + driver2 + "/transfer", Map.of("targetFleetId", "1"), 200);
        assertEquals(1L, count("SELECT COUNT(*) FROM member_user WHERE id=? AND fleet_id=1", Long.parseLong(driver2)));
        request(manager, "/api/fleets/1/members/" + driver2 + "/remove", Map.of(), 200);
        assertEquals(1L, count("SELECT COUNT(*) FROM member_user WHERE id=? AND fleet_id IS NULL", Long.parseLong(driver2)));
        var invitation = request(manager, "/api/fleets/1/invitations", Map.of("userId", driver2), 201);
        assertEquals(1L, count("SELECT COUNT(*) FROM member_user WHERE id=? AND fleet_id IS NULL", Long.parseLong(driver2)));
        var otherDriver = login(first, "Password123!");
        request(otherDriver, "/api/me/fleet-invitations/" + invitation.path("id").asText() + "/response", Map.of("decision", "ACCEPTED"), 404);
        var driverSession = login(second, "Password123!");
        request(driverSession, "/api/me/fleet-invitations/" + invitation.path("id").asText() + "/response", Map.of("decision", "ACCEPTED"), 200);
        assertEquals(1L, count("SELECT COUNT(*) FROM member_user WHERE id=? AND fleet_id=1", Long.parseLong(driver2)));
    }

    @Test
    void realAuthorizationReadsRejectStaleWritesAndHideTestPermissions() throws Exception {
        var admin = login("demo_staff_04", "Demo123!");
        jdbc.update("INSERT INTO sys_role(role_code,role_name,status) VALUES(?,?,'ACTIVE')", tag, tag);
        long role = jdbc.queryForObject("SELECT id FROM sys_role WHERE role_code=?", Long.class, tag);
        long testPermission = jdbc.queryForObject("SELECT id FROM sys_permission WHERE permission_code LIKE 'test:action:%' LIMIT 1", Long.class);
        long realPermission = jdbc.queryForObject("SELECT id FROM sys_permission WHERE permission_code='assets:write'", Long.class);
        jdbc.update("INSERT INTO sys_role_permission(role_id,permission_id) VALUES(?,?)", role, testPermission);
        mvc.perform(get("/api/permissions").session(admin.session()).param("pageSize", "100"))
                .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("test:action:"))));
        mvc.perform(get("/api/roles/" + role + "/permissions").session(admin.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.permissionIds[0]").value(Long.toString(testPermission)));
        var body = Map.of("permissionIds", List.of(Long.toString(testPermission), Long.toString(realPermission)), "expectedPermissionIds", List.of(Long.toString(testPermission)));
        mvc.perform(patch("/api/roles/" + role + "/permissions").session(admin.session()).header("X-CSRF-TOKEN", admin.token()).contentType("application/json").content(json.writeValueAsString(body)))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/roles/" + role + "/permissions").session(admin.session()).header("X-CSRF-TOKEN", admin.token()).contentType("application/json").content(json.writeValueAsString(body)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        assertEquals(2L, count("SELECT COUNT(*) FROM sys_role_permission WHERE role_id=?", role));
        mvc.perform(get("/api/accounts").session(admin.session())).andExpect(status().isOk());
        mvc.perform(get("/api/accounts/44/roles").session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.roleIds").isArray());
        var current = mvc.perform(get("/api/accounts/1/roles").session(admin.session())).andExpect(status().isOk()).andReturn();
        var existing = new java.util.ArrayList<String>();
        data(current.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("roleIds").forEach(id -> existing.add(id.asText()));
        var next = new java.util.ArrayList<>(existing); next.add(Long.toString(role));
        var accountBody = Map.of("roleIds", next, "expectedRoleIds", existing);
        mvc.perform(patch("/api/accounts/1/roles").session(admin.session()).header("X-CSRF-TOKEN", admin.token()).contentType("application/json").content(json.writeValueAsString(accountBody))).andExpect(status().isOk());
        mvc.perform(patch("/api/accounts/1/roles").session(admin.session()).header("X-CSRF-TOKEN", admin.token()).contentType("application/json").content(json.writeValueAsString(accountBody))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    }

    private Session csrf(MockHttpSession session) throws Exception {
        var get = get("/api/auth/csrf"); if (session != null) get.session(session);
        var response = mvc.perform(get).andExpect(status().isOk()).andReturn();
        var body = data(response.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return new Session((MockHttpSession) response.getRequest().getSession(false), body.path("token").asText());
    }
    private Session login(String username, String password) throws Exception {
        var initial = csrf(null);
        mvc.perform(post("/api/auth/login").session(initial.session()).header("X-CSRF-TOKEN", initial.token()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("username", username, "password", password)))).andExpect(status().isOk());
        return csrf(initial.session());
    }
    private JsonNode request(Session session, String path, Object body, int status) throws Exception {
        var response = mvc.perform(post(path).session(session.session()).header("X-CSRF-TOKEN", session.token())
                .contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().is(status)).andReturn();
        return data(response.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
    private JsonNode data(String response) throws Exception { return json.readTree(response).path("data"); }
    private JsonNode findById(JsonNode items, String id) { for (var item : items) if (id.equals(item.path("id").asText())) return item; fail("Missing item " + id); return null; }
    private long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private static String normalize(String path) { return path.replace('/', '\\').replaceAll("\\\\+$", "").toLowerCase(); }
    private record Session(MockHttpSession session, String token) { }
}
