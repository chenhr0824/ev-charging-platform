package com.evcharging.membership;

import com.evcharging.common.BusinessException;
import com.evcharging.common.SensitiveFields;
import com.evcharging.membership.dto.CouponResult;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.service.WalletService;
import com.evcharging.membership.service.facade.MemberFacade;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Opt-in integration test: the caller must provide a disposable, pre-seeded MySQL instance. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named = "EV_TEST_MYSQL_URL", matches = ".+")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MembershipMySqlIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired WalletService wallet;
    @Autowired MemberFacade member;
    @Autowired PlatformTransactionManager transactions;
    @Autowired SensitiveFields sensitive;

    private final String prefix = "D" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private long nextId = 1_000_000_000L + (System.nanoTime() & 0x0000ffffffffL);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("EV_TEST_MYSQL_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("EV_TEST_MYSQL_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("EV_TEST_MYSQL_PASSWORD"));
    }

    @BeforeEach
    void verifyDisposableServer() {
        var expectedDir = System.getenv("EV_TEST_MYSQL_DATADIR");
        var expectedUuid = System.getenv("EV_TEST_MYSQL_UUID");
        assertNotNull(expectedDir, "Set the expected temporary data directory before running this test");
        assertNotNull(expectedUuid, "Set the expected temporary server UUID before running this test");
        assertTrue(System.getenv("EV_TEST_MYSQL_URL").startsWith("jdbc:mysql://127.0.0.1:"));
        assertEquals(normalizePath(expectedDir), normalizePath(jdbc.queryForObject("SELECT @@datadir", String.class)));
        assertEquals(expectedUuid, jdbc.queryForObject("SELECT @@server_uuid", String.class));
        String version = jdbc.queryForObject("SELECT @@version", String.class).split("-", 2)[0];
        assertTrue(version.startsWith("8.0.") || version.startsWith("8.4."),
                "需要 MySQL 8.0.x 或 8.4.x，实际版本为 " + version);
        assertEquals("ev_charging", jdbc.queryForObject("SELECT DATABASE()", String.class));
        assertEquals("+00:00", jdbc.queryForObject("SELECT @@session.time_zone", String.class));
    }

    @Test
    @Order(1)
    void profilesVehiclesAndLiveAuthorization() throws Exception {
        long ownerRole = id("SELECT id FROM sys_role WHERE role_code='OWNER'");
        jdbc.update("INSERT IGNORE INTO sys_user_role(account_id,role_id) VALUES(2,?)", ownerRole);
        var owner = login("demo_owner_01");
        var other = login("demo_owner_02");
        var fleet = login("demo_fleet_01");
        var admin = login("demo_staff_04");

        mvc.perform(get("/api/me/profile").session(owner.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("1"));
        mvc.perform(get("/api/me/vehicles").session(owner.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value("1"));
        mvc.perform(get("/api/roles").session(owner.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/fleets/2").session(fleet.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/roles").session(admin.session())).andExpect(status().isOk());
        mvc.perform(get("/api/permissions").session(admin.session())).andExpect(status().isOk());
        mvc.perform(patch("/api/me/profile").session(owner.session()).header("X-CSRF-TOKEN", owner.token())
                .contentType("application/json").content("{\"accountId\":\"2\"}"))
                .andExpect(status().isBadRequest());

        var seededCipher = jdbc.queryForObject("SELECT plate_cipher FROM member_vehicle WHERE id=1", byte[].class);
        String seededPlate = sensitive.decrypt(seededCipher);
        assertEquals(jdbc.queryForObject("SELECT plate_hash FROM member_vehicle WHERE id=1", String.class),
                sensitive.hmac(seededPlate.trim().toUpperCase(Locale.ROOT)));
        var seededVehicle = Map.of("plateNo", seededPlate, "model", "示例电动车", "batteryCapacityKwh", "80.00",
                "maxChargePowerKw", "120.00", "fastChargeSupported", true);
        mvc.perform(post("/api/me/vehicle-bindings").session(other.session()).header("X-CSRF-TOKEN", other.token())
                .contentType("application/json").content(json.writeValueAsString(seededVehicle)))
                .andExpect(status().isConflict());

        String phone = "13800000911";
        mvc.perform(patch("/api/me/profile").session(owner.session()).header("X-CSRF-TOKEN", owner.token())
                .contentType("application/json").content(json.writeValueAsString(Map.of("phone", "+86" + phone))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.phoneMask").value("138****0911"));
        var cipher = jdbc.queryForObject("SELECT phone_cipher FROM sys_account WHERE id=1", byte[].class);
        assertNotNull(cipher);
        assertEquals(phone, sensitive.decrypt(cipher));
        assertNotEquals(phone, new String(cipher, StandardCharsets.UTF_8));
        mvc.perform(patch("/api/me/profile").session(owner.session()).header("X-CSRF-TOKEN", owner.token())
                .contentType("application/json").content("{\"phone\":null}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.phoneMask").doesNotExist());

        String plate = "京" + prefix.toUpperCase(Locale.ROOT);
        var body = Map.of("plateNo", plate, "model", "测试车型", "batteryCapacityKwh", "80.00",
                "maxChargePowerKw", "120.00", "fastChargeSupported", true);
        var created = mvc.perform(post("/api/me/vehicle-bindings").session(owner.session())
                        .header("X-CSRF-TOKEN", owner.token()).contentType("application/json")
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.plateMask").value("京****" + plate.substring(plate.length() - 1)))
                .andReturn();
        var vehicle = payload(created.getResponse().getContentAsString(StandardCharsets.UTF_8));
        long vehicleId = vehicle.path("id").asLong();
        long bindingId = vehicle.path("bindingId").asLong();
        mvc.perform(post("/api/me/vehicle-bindings").session(other.session()).header("X-CSRF-TOKEN", other.token())
                .contentType("application/json").content(json.writeValueAsString(body)))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/me/vehicle-bindings/" + bindingId + "/unbind").session(other.session())
                .header("X-CSRF-TOKEN", other.token()).contentType("application/json").content("{}"))
                .andExpect(status().isNotFound());
        long active = newId();
        insertOrder(active, 1, vehicleId, 5, LocalDate.of(2028, 1, 1), "CHARGING", "0.00", "10.00");
        mvc.perform(post("/api/me/vehicle-bindings/" + bindingId + "/unbind").session(owner.session())
                .header("X-CSRF-TOKEN", owner.token()).contentType("application/json").content("{}"))
                .andExpect(status().isConflict());
        jdbc.update("UPDATE charging_order SET status='CANCELLED',end_time=UTC_TIMESTAMP(3) WHERE id=?", active);
        mvc.perform(post("/api/me/vehicle-bindings/" + bindingId + "/unbind").session(owner.session())
                .header("X-CSRF-TOKEN", owner.token()).contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ENDED"));
        mvc.perform(post("/api/me/vehicle-bindings").session(other.session()).header("X-CSRF-TOKEN", other.token())
                .contentType("application/json").content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.id").value(Long.toString(vehicleId)));

        long role = newId();
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,status) VALUES(?,?,?,'ACTIVE')", role, prefix, "测试角色");
        long permission = id("SELECT id FROM sys_permission WHERE permission_code='monitoring:read'");
        mvc.perform(patch("/api/roles/" + role + "/permissions").session(admin.session())
                .header("X-CSRF-TOKEN", admin.token()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("permissionIds", List.of(Long.toString(permission))))))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/accounts/2/roles").session(admin.session()).header("X-CSRF-TOKEN", admin.token())
                .contentType("application/json")
                .content(json.writeValueAsString(Map.of("roleIds", List.of(Long.toString(ownerRole), Long.toString(role))))))
                .andExpect(status().isOk());
        var changed = mvc.perform(get("/api/me").session(other.session())).andExpect(status().isOk()).andReturn();
        assertTrue(changed.getResponse().getContentAsString().contains("monitoring:read"));
        mvc.perform(patch("/api/roles/" + role + "/permissions").session(admin.session())
                .header("X-CSRF-TOKEN", admin.token()).contentType("application/json").content("{\"permissionIds\":[]}"))
                .andExpect(status().isOk());
        changed = mvc.perform(get("/api/me").session(other.session())).andExpect(status().isOk()).andReturn();
        assertFalse(changed.getResponse().getContentAsString().contains("monitoring:read"));
    }

    @Test
    @Order(2)
    void walletConcurrencyRefundAndCallerRollback() throws Exception {
        var ownerSession = login("demo_owner_01");
        mvc.perform(get("/api/me/wallet").session(ownerSession.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("1"));
        mvc.perform(get("/api/me/wallet/transactions").session(ownerSession.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isArray());
        String apiBody = json.writeValueAsString(Map.of("idempotencyKey", prefix + "-api-recharge", "amount", "2.00"));
        mvc.perform(post("/api/me/wallet/recharges").session(ownerSession.session()).header("X-CSRF-TOKEN", ownerSession.token())
                .contentType("application/json").content(apiBody)).andExpect(status().isCreated());
        mvc.perform(post("/api/me/wallet/recharges").session(ownerSession.session()).header("X-CSRF-TOKEN", ownerSession.token())
                .contentType("application/json").content(apiBody)).andExpect(status().isOk());
        String rechargeKey = prefix + "-recharge";
        BigDecimal before = balance();
        var rechargeResults = parallel(() -> wallet.recharge(1L, money("5.00"), rechargeKey),
                () -> wallet.recharge(1L, money("5.00"), rechargeKey));
        assertEquals(1, rechargeResults.stream().filter(WalletService.RechargeResult::replayed).count());
        assertEquals(0, balance().compareTo(before.add(money("5.00"))));
        assertEquals(1L, id("SELECT COUNT(*) FROM account_transaction WHERE idempotency_key=?", rechargeKey));
        var conflict = assertThrows(BusinessException.class, () -> wallet.recharge(1L, money("6.00"), rechargeKey));
        assertEquals("IDEMPOTENCY_CONFLICT", conflict.code());
        assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,
                () -> member.debitForPayment(1L, 1L, 1L, money("1.00"), prefix + "-no-tx"));
        jdbc.update("UPDATE member_account SET status='FROZEN' WHERE user_id=1");
        try {
            assertEquals("ACCOUNT_FROZEN", assertThrows(BusinessException.class,
                    () -> wallet.recharge(1L, money("1.00"), prefix + "-frozen")).code());
        } finally {
            jdbc.update("UPDATE member_account SET status='ACTIVE' WHERE user_id=1");
        }

        long orderA = newId(), orderB = newId(), paymentA = newId(), paymentB = newId();
        BigDecimal beforeDebits = balance();
        BigDecimal debitAmount = beforeDebits.divide(new BigDecimal("2"), 2, RoundingMode.DOWN).add(money("0.01"));
        insertOrder(orderA, 1, 1, 6, LocalDate.of(2028, 2, 1), "PENDING_PAYMENT", debitAmount.toPlainString(), null);
        insertOrder(orderB, 1, 1, 7, LocalDate.of(2028, 2, 1), "PENDING_PAYMENT", debitAmount.toPlainString(), null);
        var outcomes = parallel(() -> attemptDebit(orderA, paymentA, debitAmount), () -> attemptDebit(orderB, paymentB, debitAmount));
        assertEquals(1, outcomes.stream().filter(Boolean::booleanValue).count());
        assertEquals(0, balance().compareTo(beforeDebits.subtract(debitAmount)));
        long successfulPayment = outcomes.get(0) ? paymentA : paymentB;
        long successfulOrder = outcomes.get(0) ? orderA : orderB;
        assertEquals(1L, id("SELECT COUNT(*) FROM payment_record WHERE id IN (?,?)", paymentA, paymentB));
        var replay = tx().execute(status -> {
            lockPaymentContext(successfulOrder);
            return member.debitForPayment(1L, successfulOrder, successfulPayment, debitAmount,
                    prefix + "-pay-" + successfulPayment);
        });
        assertNotNull(replay);
        assertEquals(1L, id("SELECT COUNT(*) FROM account_transaction WHERE payment_id=? AND biz_type='PAYMENT'", successfulPayment));

        long refund = newId();
        BigDecimal refundAmount = debitAmount.divide(new BigDecimal("4"), 2, RoundingMode.DOWN).max(money("0.01"));
        tx().executeWithoutResult(status -> {
            lockPaymentContext(successfulOrder);
            jdbc.update("INSERT INTO payment_refund(id,refund_no,idempotency_key,order_id,payment_id,amount,status,requested_at,completed_at) "
                    + "VALUES(?,?,?,?,?,?,'SUCCEEDED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))",
                    refund, prefix + "-refund", prefix + "-refund-b", successfulOrder, successfulPayment, refundAmount);
            member.creditForRefund(1L, successfulOrder, successfulPayment, refund, refundAmount, prefix + "-refund-wallet");
        });
        BigDecimal afterRefund = balance();
        tx().executeWithoutResult(status -> {
            lockPaymentContext(successfulOrder);
            member.creditForRefund(1L, successfulOrder, successfulPayment, refund, refundAmount, prefix + "-refund-wallet");
        });
        assertEquals(0, balance().compareTo(afterRefund));
        assertEquals(1L, id("SELECT COUNT(*) FROM account_transaction WHERE payment_refund_id=?", refund));
        var refundConflict = assertThrows(BusinessException.class, () -> tx().executeWithoutResult(status -> {
            lockPaymentContext(successfulOrder);
            member.creditForRefund(1L, successfulOrder, successfulPayment, refund, refundAmount.add(money("0.01")), prefix + "-refund-wallet");
        }));
        assertEquals("IDEMPOTENCY_CONFLICT", refundConflict.code());
        assertEquals(0, balance().compareTo(afterRefund));

        long rolledOrder = newId(), rolledPayment = newId();
        insertOrder(rolledOrder, 1, 1, 8, LocalDate.of(2028, 3, 1), "PENDING_PAYMENT", "20.00", null);
        BigDecimal beforeRollback = balance();
        BigDecimal rollbackAmount = beforeRollback.min(money("1.00"));
        assertThrows(DeliberateRollback.class, () -> tx().executeWithoutResult(status -> {
            lockPaymentContext(rolledOrder);
            insertPayment(rolledPayment, rolledOrder, rollbackAmount);
            member.debitForPayment(1L, rolledOrder, rolledPayment, rollbackAmount, prefix + "-rollback");
            throw new DeliberateRollback();
        }));
        assertEquals(0, balance().compareTo(beforeRollback));
        assertEquals(0L, id("SELECT COUNT(*) FROM payment_record WHERE id=?", rolledPayment));
        assertEquals(0L, id("SELECT COUNT(*) FROM account_transaction WHERE idempotency_key=?", prefix + "-rollback"));
    }

    @Test
    @Order(3)
    void quotaUsesCompletedNetAmountsAndSerializesReservations() throws Exception {
        var fleet = login("demo_fleet_01");
        mvc.perform(get("/api/fleets/1/members").session(fleet.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());
        BigDecimal originalFleetLimit = jdbc.queryForObject("SELECT credit_limit FROM fleet WHERE id=1", BigDecimal.class);
        BigDecimal originalMemberLimit = jdbc.queryForObject("SELECT member_monthly_limit FROM member_user WHERE id=1", BigDecimal.class);
        BigDecimal originalOtherLimit = jdbc.queryForObject("SELECT member_monthly_limit FROM member_user WHERE id=2", BigDecimal.class);
        Long originalOtherFleet = jdbc.queryForObject("SELECT fleet_id FROM member_user WHERE id=2", Long.class);
        long currentMonthOrder = newId(), currentMonthPayment = newId();
        long paid = newId(), payment = newId(), refund = newId(), charging = newId(), first = newId(), second = newId();
        try {
            LocalDate currentMonth = YearMonth.now(ZoneId.of("Asia/Shanghai")).atDay(1);
            insertOrder(currentMonthOrder, 1, 1, 9, currentMonth, "PAID", "2.00", null);
            insertPayment(currentMonthPayment, currentMonthOrder, money("2.00"));
            mvc.perform(patch("/api/fleets/1/limits").session(fleet.session()).header("X-CSRF-TOKEN", fleet.token())
                    .contentType("application/json").content("{\"creditLimit\":\"1.00\"}"))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
            mvc.perform(patch("/api/fleets/1/members/1/limits").session(fleet.session()).header("X-CSRF-TOKEN", fleet.token())
                    .contentType("application/json").content("{\"memberMonthlyLimit\":\"1.00\"}"))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

            LocalDate period = unusedPeriod();
            mvc.perform(patch("/api/fleets/1/limits").session(fleet.session()).header("X-CSRF-TOKEN", fleet.token())
                    .contentType("application/json").content("{\"creditLimit\":\"200.00\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.creditLimit").value("200.00"));
            mvc.perform(patch("/api/fleets/1/members/1/limits").session(fleet.session()).header("X-CSRF-TOKEN", fleet.token())
                    .contentType("application/json").content("{\"memberMonthlyLimit\":\"180.00\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.memberMonthlyLimit").value("180.00"));
            insertOrder(paid, 1, 1, 9, period, "PAID", "120.00", null);
            insertPayment(payment, paid, money("120.00"));
            jdbc.update("INSERT INTO payment_refund(id,refund_no,idempotency_key,order_id,payment_id,amount,status,requested_at,completed_at) "
                    + "VALUES(?,?,?,?,?,20.00,'SUCCEEDED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))",
                    refund, prefix + "-quota-refund", prefix + "-quota-rk", paid, payment);
            insertOrder(charging, 1, 1, 10, period, "CHARGING", "0.00", "50.00");
            assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,
                    () -> member.lockAndValidateStart(owner(1), 1L, period));
            var result = tx().execute(status -> member.lockAndValidateStart(owner(1), 1L, period));
            assertNotNull(result);
            assertEquals(0, result.quotaReservedAmount().compareTo(money("30.00")));
            mvc.perform(get("/api/fleets/1/usage").session(fleet.session()).param("period", period.toString().substring(0, 7)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.usedAmount").value("100.00"))
                    .andExpect(jsonPath("$.data.reservedAmount").value("50.00"));

            jdbc.update("UPDATE charging_order SET status='CANCELLED',end_time=UTC_TIMESTAMP(3) WHERE id=?", charging);
            mvc.perform(patch("/api/fleets/1/limits").session(fleet.session()).header("X-CSRF-TOKEN", fleet.token())
                    .contentType("application/json").content("{\"creditLimit\":\"100.00\"}"))
                    .andExpect(status().isOk());
            mvc.perform(patch("/api/fleets/1/members/1/limits").session(fleet.session()).header("X-CSRF-TOKEN", fleet.token())
                    .contentType("application/json").content("{\"memberMonthlyLimit\":null}"))
                    .andExpect(status().isOk());
            jdbc.update("UPDATE member_user SET fleet_id=1,member_monthly_limit=NULL WHERE id=2");
            LocalDate racePeriod = period.plusMonths(1);
            var outcomes = parallel(() -> attemptReservation(1, 1, 18, first, racePeriod),
                    () -> attemptReservation(2, 2, 19, second, racePeriod));
            assertEquals(1, outcomes.stream().filter(Boolean::booleanValue).count());
            assertEquals(1L, id("SELECT COUNT(*) FROM charging_order WHERE id IN (?,?)", first, second));
            assertEquals(0, jdbc.queryForObject("SELECT SUM(quota_reserved_amount) FROM charging_order WHERE id IN (?,?)",
                    BigDecimal.class, first, second).compareTo(money("100.00")));
        } finally {
            jdbc.update("DELETE FROM payment_record WHERE id=?", currentMonthPayment);
            jdbc.update("DELETE FROM charging_order WHERE id=?", currentMonthOrder);
            jdbc.update("UPDATE charging_order SET status='CANCELLED',end_time=UTC_TIMESTAMP(3) WHERE id IN (?,?,?) AND status='CHARGING'",
                    charging, first, second);
            jdbc.update("UPDATE member_user SET member_monthly_limit=? WHERE id=1", originalMemberLimit);
            jdbc.update("UPDATE member_user SET fleet_id=?,member_monthly_limit=? WHERE id=2", originalOtherFleet, originalOtherLimit);
            jdbc.update("UPDATE fleet SET credit_limit=? WHERE id=1", originalFleetLimit);
        }
    }

    @Test
    @Order(4)
    void couponPreviewRedemptionAndRollback() throws Exception {
        var admin = login("demo_staff_04");
        var ownerSession = login("demo_owner_01");
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var draft = Map.of("activityName", prefix, "faceValue", "10.00", "thresholdAmount", "20.00",
                "validFrom", now.minusSeconds(60).toString(), "validTo", now.plusSeconds(3600).toString(),
                "totalQuota", 2, "applicableStationId", "1", "targetMemberLevel", "GOLD", "targetUserId", "1");
        var created = mvc.perform(post("/api/coupon-activities").session(admin.session()).header("X-CSRF-TOKEN", admin.token())
                .contentType("application/json").content(json.writeValueAsString(draft))).andExpect(status().isCreated()).andReturn();
        long activity = payload(created.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("id").asLong();
        mvc.perform(post("/api/coupon-activities/" + activity + "/status").session(admin.session())
                .header("X-CSRF-TOKEN", admin.token()).contentType("application/json").content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/coupon-activities/" + activity + "/issues").session(admin.session())
                .header("X-CSRF-TOKEN", admin.token()).contentType("application/json").content("{\"userIds\":[\"1\",\"2\"]}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COUPON_UNAVAILABLE"));
        assertEquals(0L, id("SELECT COUNT(*) FROM coupon_issue WHERE activity_id=?", activity));
        assertEquals(0L, id("SELECT issued_count FROM coupon_activity WHERE id=?", activity));
        var issued = mvc.perform(post("/api/coupon-activities/" + activity + "/issues").session(admin.session())
                .header("X-CSRF-TOKEN", admin.token()).contentType("application/json").content("{\"userIds\":[\"1\"]}"))
                .andExpect(status().isCreated()).andReturn();
        long issue = payload(issued.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("items").get(0).path("id").asLong();
        var preview = mvc.perform(get("/api/me/coupons").session(ownerSession.session()).param("stationId", "2")
                .param("orderAmount", "30.00")).andExpect(status().isOk()).andReturn();
        assertEquals("STATION_MISMATCH", coupon(preview.getResponse().getContentAsString(StandardCharsets.UTF_8), issue).path("reason").asText());
        preview = mvc.perform(get("/api/me/coupons").session(ownerSession.session()).param("stationId", "1")
                .param("orderAmount", "10.00")).andExpect(status().isOk()).andReturn();
        assertEquals("THRESHOLD_NOT_MET", coupon(preview.getResponse().getContentAsString(StandardCharsets.UTF_8), issue).path("reason").asText());
        jdbc.update("UPDATE coupon_issue SET target_member_level_snapshot='NORMAL' WHERE id=?", issue);
        preview = mvc.perform(get("/api/me/coupons").session(ownerSession.session()).param("stationId", "1")
                .param("orderAmount", "30.00")).andExpect(status().isOk()).andReturn();
        assertEquals("LEVEL_MISMATCH", coupon(preview.getResponse().getContentAsString(StandardCharsets.UTF_8), issue).path("reason").asText());
        jdbc.update("UPDATE coupon_issue SET target_member_level_snapshot='GOLD' WHERE id=?", issue);
        long order = newId();
        insertOrder(order, 1, 1, 1, LocalDate.of(2028, 7, 1), "PENDING_PAYMENT", "30.00", null);
        jdbc.update("UPDATE coupon_issue SET threshold_snapshot=0 WHERE id=?", issue);
        preview = mvc.perform(get("/api/me/coupons").session(ownerSession.session()).param("stationId", "1")
                .param("orderAmount", "0.00")).andExpect(status().isOk()).andReturn();
        assertTrue(coupon(preview.getResponse().getContentAsString(StandardCharsets.UTF_8), issue).path("eligible").asBoolean());
        var zero = tx().execute(status -> {
            lockCouponContext(order);
            return member.redeemCoupon(1L, order, 1L, issue, money("0.00"), now, owner(1));
        });
        assertNotNull(zero);
        assertEquals(money("0.00"), zero.discountAmount());
        assertNull(zero.redemptionId());
        assertEquals(0L, id("SELECT COUNT(*) FROM coupon_redemption WHERE issue_id=?", issue));
        jdbc.update("UPDATE coupon_issue SET threshold_snapshot=20.00 WHERE id=?", issue);
        assertEquals("COUPON_UNAVAILABLE", assertThrows(BusinessException.class, () ->
                redeem(order, issue, now.plusSeconds(7200), owner(1))).code());
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> redeem(order, issue, now, owner(2)));
        assertThrows(DeliberateRollback.class, () -> tx().executeWithoutResult(status -> {
            lockCouponContext(order);
            member.redeemCoupon(1L, order, 1L, issue, money("30.00"), now, owner(1));
            throw new DeliberateRollback();
        }));
        assertEquals("UNUSED", jdbc.queryForObject("SELECT status FROM coupon_issue WHERE id=?", String.class, issue));
        assertEquals(0L, id("SELECT COUNT(*) FROM coupon_redemption WHERE issue_id=?", issue));
        var redeemed = redeem(order, issue, now, owner(1));
        assertNotNull(redeemed);
        assertEquals(0, redeemed.discountAmount().compareTo(money("10.00")));
        assertEquals("COUPON_UNAVAILABLE", assertThrows(BusinessException.class, () -> redeem(order, issue, now, owner(1))).code());
    }

    private boolean attemptDebit(long order, long payment, BigDecimal amount) {
        try {
            tx().executeWithoutResult(status -> {
                lockPaymentContext(order);
                insertPayment(payment, order, amount);
                member.debitForPayment(1L, order, payment, amount, prefix + "-pay-" + payment);
            });
            return true;
        } catch (BusinessException failure) {
            if (!"BALANCE_INSUFFICIENT".equals(failure.code())) throw failure;
            return false;
        }
    }

    private boolean attemptReservation(long user, long vehicle, long gun, long order, LocalDate period) {
        try {
            tx().executeWithoutResult(status -> {
                var eligible = member.lockAndValidateStart(owner(user), vehicle, period);
                insertOrder(order, user, vehicle, gun, period, "CHARGING", "0.00", eligible.quotaReservedAmount().toPlainString());
            });
            return true;
        } catch (BusinessException failure) {
            if (!"QUOTA_EXCEEDED".equals(failure.code())) throw failure;
            return false;
        }
    }

    private void lockPaymentContext(long order) {
        jdbc.queryForObject("SELECT id FROM member_user WHERE id=1 FOR UPDATE", Long.class);
        jdbc.queryForObject("SELECT id FROM fleet WHERE id=1 FOR UPDATE", Long.class);
        jdbc.queryForObject("SELECT id FROM charging_order WHERE id=? FOR UPDATE", Long.class, order);
        jdbc.queryForObject("SELECT id FROM member_account WHERE user_id=1 FOR UPDATE", Long.class);
    }

    private CouponResult redeem(long order, long issue, Instant at, CurrentActor actor) {
        return tx().execute(status -> {
            lockCouponContext(order);
            return member.redeemCoupon(1L, order, 1L, issue, money("30.00"), at, actor);
        });
    }

    private void lockCouponContext(long order) {
        jdbc.queryForObject("SELECT id FROM member_user WHERE id=1 FOR UPDATE", Long.class);
        jdbc.queryForObject("SELECT id FROM fleet WHERE id=1 FOR UPDATE", Long.class);
        jdbc.queryForObject("SELECT id FROM charging_pile WHERE id=1 FOR UPDATE", Long.class);
        jdbc.queryForObject("SELECT id FROM charging_gun WHERE id=1 FOR UPDATE", Long.class);
        jdbc.queryForObject("SELECT id FROM charging_order WHERE id=? FOR UPDATE", Long.class, order);
    }

    private void insertOrder(long id, long user, long vehicle, long gun, LocalDate period, String state,
                             String total, String reserved) {
        jdbc.update("INSERT INTO charging_order(id,order_no,user_id,vehicle_id,gun_id,station_id_snapshot,operator_id_snapshot,"
                        + "fleet_id_snapshot,quota_period_start,quota_reserved_amount,start_time,end_time,status,total_amount,discount_amount,payable_amount) "
                        + "VALUES(?,?,?,?,?,?,?,1,?,?,UTC_TIMESTAMP(3),IF(?='CHARGING',NULL,UTC_TIMESTAMP(3)),?,?,0,?)",
                id, prefix + "-" + id, user, vehicle, gun, gun, gun, period, reserved == null ? null : money(reserved), state,
                state, money(total), money(total));
    }

    private void insertPayment(long id, long order, BigDecimal amount) {
        jdbc.update("INSERT INTO payment_record(id,payment_no,order_id,payment_channel,transaction_no,amount,paid_at) "
                        + "VALUES(?,?,?,'BALANCE',?,?,UTC_TIMESTAMP(3))", id, prefix + "-p-" + id, order,
                prefix + "-txn-" + id, amount);
    }

    private Session login(String username) throws Exception {
        var initial = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) initial.getRequest().getSession(false);
        String token = payload(initial.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("token").asText();
        var loggedIn = mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN", token)
                .contentType("application/json").content(json.writeValueAsString(Map.of("username", username, "password", "Demo123!"))))
                .andExpect(status().isOk()).andReturn();
        session = (MockHttpSession) loggedIn.getRequest().getSession(false);
        var renewed = mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
        return new Session(session, payload(renewed.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("token").asText());
    }

    private JsonNode payload(String response) throws Exception { return json.readTree(response).path("data"); }
    private JsonNode coupon(String response, long id) throws Exception {
        for (var item : payload(response).path("items")) if (item.path("id").asLong() == id) return item;
        fail("Issued coupon not returned");
        return null;
    }
    private long id(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private LocalDate unusedPeriod() {
        var candidate = LocalDate.of(2030, 1, 1);
        for (int i = 0; i < 600; i++, candidate = candidate.plusMonths(1)) {
            if (id("SELECT COUNT(*) FROM charging_order WHERE quota_period_start IN (?,?)", candidate, candidate.plusMonths(1)) == 0) {
                return candidate;
            }
        }
        throw new IllegalStateException("No unused test period found");
    }
    private synchronized long newId() { return nextId++; }
    private BigDecimal balance() { return jdbc.queryForObject("SELECT balance FROM member_account WHERE user_id=1", BigDecimal.class); }
    private static BigDecimal money(String value) { return new BigDecimal(value); }
    private static CurrentActor owner(long id) { return new CurrentActor(id, id, 1L, List.of("OWNER"), List.of("orders:self", "membership:self"), false, List.of()); }
    private TransactionTemplate tx() {
        var template = new TransactionTemplate(transactions);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return template;
    }
    private static <T> List<T> parallel(Callable<T> first, Callable<T> second) throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try {
            var a = executor.submit(() -> { ready.countDown(); start.await(); return first.call(); });
            var b = executor.submit(() -> { ready.countDown(); start.await(); return second.call(); });
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }
    private static String normalizePath(String path) { return path.replace('/', '\\').replaceAll("\\\\+$", "").toLowerCase(); }
    private record Session(MockHttpSession session, String token) { }
    private static final class DeliberateRollback extends RuntimeException { }
}
