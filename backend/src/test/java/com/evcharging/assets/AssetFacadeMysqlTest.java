package com.evcharging.assets;

import com.evcharging.assets.dto.DeviceContext;
import com.evcharging.assets.dto.GunContext;
import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.service.AssetException;
import com.evcharging.assets.service.facade.AssetBillingBridge;
import com.evcharging.assets.service.facade.AssetFacade;
import com.evcharging.billing.integration.AssetPort;
import com.evcharging.security.CurrentActor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;

/** Runs against an isolated initialized MySQL schema supplied by the acceptance harness. */
@SpringBootTest(properties = {
        "spring.datasource.url=${assets.test.url}",
        "spring.datasource.username=root",
        "spring.datasource.password=${EV_ASSET_TEST_PASSWORD:}"
})
@EnabledIfSystemProperty(named = "assets.mysql.tests", matches = "true")
class AssetFacadeMysqlTest {
    private static final long PILE = 900001;
    private static final long FIRST = 900001;
    private static final long SECOND = 900002;
    private static final long MISSING_GUN = Long.MAX_VALUE;
    private static final String SUPPLEMENTARY_CHARACTER = "\uD83D\uDE80";
    private static final AssetActor ACTOR = new AssetActor(41L, Set.of("ADMIN"),
            Set.of("assets:read", "assets:write", "assets:review", "orders:self", "monitoring:manage"),
            true, Set.of());
    @Autowired AssetFacade facade;
    @Autowired AssetBillingBridge billing;
    @Autowired AssetPort billingPort;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;

    private TransactionTemplate tx() {
        TransactionTemplate tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return tx;
    }

    @BeforeEach
    void fixture() {
        clean();
        LocalDateTime past = utc(Instant.now().minusSeconds(3600));
        LocalDateTime accepted = utc(Instant.now().minusSeconds(1800));
        LocalDateTime current = utc(Instant.now());
        jdbc.update("INSERT INTO operator(id,operator_code,operator_name,enabled) VALUES (900001,'FACADE-OP','Facade test',1)");
        jdbc.update("INSERT INTO station(id,station_code,operator_id,station_name,address,longitude,latitude,parking_spaces,business_hours,parking_fee_standard,status) VALUES(900001,'FACADE-ST',900001,'Facade test','Test',0,0,2,'24h','Free','OPERATING')");
        jdbc.update("INSERT INTO charging_pile(id,pile_code,station_id,model,rated_power_kw,gun_capacity,communication_protocol,warranty_expires_on,status,enabled,last_heartbeat_at,monitoring_started_at,created_at) VALUES(900001,'FACADE-P',900001,'M',120,2,'OCPP','2030-01-01','IDLE',1,?,?,?)",
                current, past, past);
        for (long gun : List.of(FIRST, SECOND)) {
            jdbc.update("INSERT INTO charging_gun(id,gun_code,pile_id,gun_no,gun_type,interface_standard,max_power_kw,status,enabled,created_at) VALUES(?,?,900001,?,'DC_FAST','GB/T',60,'IDLE',1,?)",
                    gun, "FACADE-G"+gun, gun == FIRST ? 2 : 1, past);
        }
        jdbc.update("INSERT INTO pile_acceptance(pile_id,protocol_test_result,protocol_tested_at,acceptance_result,config_snapshot,inspector_account_id,accepted_at,notes) VALUES(900001,'PASS',?,'PASS','{}',41,?,'Test')",
                accepted, accepted);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM asset_event_receipt WHERE gun_id IN (900001,900002) OR pile_id=900001");
        jdbc.update("DELETE FROM gun_status_history WHERE gun_id IN (900001,900002)");
        jdbc.update("DELETE FROM pile_status_history WHERE pile_id=900001");
        jdbc.update("DELETE FROM charging_order WHERE gun_id IN (900001,900002)");
        jdbc.update("DELETE FROM device_alarm WHERE pile_id=900001");
        jdbc.update("DELETE FROM alarm_rule WHERE id=900001");
        jdbc.update("DELETE FROM pile_acceptance WHERE pile_id=900001");
        jdbc.update("DELETE FROM asset_change_request WHERE pile_id=900001 OR gun_id IN (900001,900002)");
        jdbc.update("DELETE FROM charging_gun WHERE id IN (900001,900002)");
        jdbc.update("DELETE FROM charging_pile WHERE id=900001");
        jdbc.update("DELETE FROM station WHERE id=900001");
        jdbc.update("DELETE FROM operator WHERE id=900001");
    }

    @Test
    void claimIsAtomicAndReplayedWithOriginalContext() {
        GunContext first = tx().execute(status -> facade.claimGun(FIRST,"facade-claim",ACTOR));
        assertEquals(FIRST, first.gunId());
        assertEquals(new BigDecimal("60.00"), first.maxPowerKw());
        assertEquals(first, tx().execute(status -> facade.claimGun(FIRST,"facade-claim",ACTOR)));
        assertEquals(1L, count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id=900001"));
        assertEquals(1L, count("SELECT COUNT(*) FROM pile_status_history WHERE pile_id=900001"));
        AssetException collision = assertThrows(AssetException.class,
                () -> tx().execute(status -> facade.refreshAvailability(FIRST, "BILLING", "facade-claim", ACTOR)));
        assertEquals("IDEMPOTENCY_CONFLICT", collision.code());
        assertEquals(SECOND, tx().execute(status -> facade.claimGun(SECOND, "facade-claim", ACTOR)).gunId());
    }

    @Test
    void stateCommandsAndBillingBridgeRequireACallerTransaction() {
        Instant now = Instant.now();
        var actor = new CurrentActor(41L, null, null, ACTOR.roles(), ACTOR.permissions(), true, Set.of());
        List<Executable> commands = List.of(
                () -> facade.claimGun(FIRST, "no-tx-claim", ACTOR),
                () -> facade.refreshAvailability(FIRST, "BILLING", "no-tx-gun", ACTOR),
                () -> facade.refreshAvailability(FIRST, "MONITORING", "no-tx-timed-gun", ACTOR, now),
                () -> facade.refreshPile(PILE, "ASSETS", "no-tx-pile", ACTOR),
                () -> facade.refreshPile(PILE, "MONITORING", "no-tx-timed-pile", ACTOR, now),
                () -> facade.coordinatePileTimeout(PILE, now, "no-tx-scan"),
                () -> facade.lockDeviceContext(PILE, FIRST),
                () -> facade.lockGunForStop(FIRST),
                () -> facade.recordHeartbeat(PILE, now),
                () -> billing.lockDeviceContext(PILE, FIRST),
                () -> billingPort.lockForStop(FIRST),
                () -> billing.claimGun(FIRST, "no-tx-bridge-claim", actor),
                () -> billing.refreshAvailability(FIRST, "billing", "no-tx-bridge-refresh", actor));
        for (Executable command : commands) {
            assertThrows(IllegalTransactionStateException.class, command);
        }
        assertFixtureHasNoStateWrites();
    }

    @Test
    void billingLockContextReturnsOrderedGunIdsAndPreservesAssetMismatch() {
        DeviceContext expected = new DeviceContext(PILE, 900001L, 900001L, List.of(FIRST, SECOND));
        assertEquals(expected, tx().execute(status -> billing.lockDeviceContext(PILE, SECOND)));
        assertEquals(expected, tx().execute(status -> billing.lockDeviceContext(PILE, null)));
        AssetException mismatch = assertThrows(AssetException.class,
                () -> tx().execute(status -> billing.lockDeviceContext(PILE, 1L)));
        assertEquals("DEVICE_RELATION_MISMATCH", mismatch.code());
        assertEquals(409, mismatch.status());
        assertFixtureHasNoStateWrites();
    }

    @ParameterizedTest(name = "billing stop lock ordering with {0} blocked")
    @CsvSource({"operator,0", "station,1", "charging_pile,2", "charging_gun,3", "charging_order,4"})
    void billingStopTakesParentLocksBeforeChildren(String blockedTable, int precedingTables)
            throws Exception {
        List<String> assetTables = List.of("operator", "station", "charging_pile", "charging_gun");
        boolean orderLock = blockedTable.equals("charging_order");
        long blockedRow = PILE;
        if (orderLock) {
            jdbc.update("INSERT INTO charging_order(order_no,user_id,vehicle_id,gun_id,station_id_snapshot,"
                    + "operator_id_snapshot,quota_period_start,start_time,status) "
                    + "VALUES('FACADE-LOCK-ORDER',1,1,?,?,?,'2026-11-01',?,'CHARGING')",
                    FIRST, PILE, PILE, utc(Instant.now()));
            blockedRow = jdbc.queryForObject("SELECT id FROM charging_order WHERE order_no='FACADE-LOCK-ORDER'", Long.class);
        }
        long rowId = blockedRow;
        var worker = Executors.newSingleThreadExecutor();
        try {
            Future<?> caller = tx().execute(blocker -> {
                jdbc.queryForObject("SELECT id FROM `" + blockedTable + "` WHERE id=? FOR UPDATE", Long.class, rowId);
                Future<?> contender = worker.submit(() -> tx().executeWithoutResult(transaction -> {
                    billingPort.lockForStop(orderLock ? FIRST : SECOND);
                    if (orderLock) {
                        jdbc.queryForObject("SELECT id FROM charging_order WHERE id=? FOR UPDATE", Long.class, rowId);
                    }
                }));
                long waitThread = awaitingLockThread(blockedTable);
                var heldTables = new HashSet<>(jdbc.queryForList("""
                        SELECT DISTINCT OBJECT_NAME FROM performance_schema.data_locks
                        WHERE THREAD_ID=? AND OBJECT_SCHEMA=DATABASE() AND LOCK_TYPE='RECORD'
                          AND LOCK_STATUS='GRANTED'
                          AND OBJECT_NAME IN ('operator','station','charging_pile','charging_gun')
                        """, String.class, waitThread));
                heldTables.remove(blockedTable);
                assertEquals(Set.copyOf(assetTables.subList(0, precedingTables)), heldTables);
                if (blockedTable.equals("charging_gun")) {
                    assertEquals(SECOND, jdbc.queryForObject(
                            "SELECT id FROM charging_gun WHERE id=? FOR UPDATE NOWAIT", Long.class, SECOND));
                }
                return contender;
            });
            caller.get(10, TimeUnit.SECONDS);
            assertFixtureHasNoStateWrites();
        } finally {
            worker.shutdownNow();
        }
    }

    private long awaitingLockThread(String blockedTable) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            List<Long> threads = jdbc.queryForList("""
                    SELECT DISTINCT requested.THREAD_ID
                    FROM performance_schema.data_lock_waits waits
                    JOIN performance_schema.data_locks requested
                      ON requested.ENGINE=waits.ENGINE
                     AND requested.ENGINE_LOCK_ID=waits.REQUESTING_ENGINE_LOCK_ID
                    JOIN performance_schema.threads blocker
                      ON blocker.THREAD_ID=waits.BLOCKING_THREAD_ID
                    WHERE blocker.PROCESSLIST_ID=CONNECTION_ID()
                      AND requested.OBJECT_SCHEMA=DATABASE() AND requested.OBJECT_NAME=?
                    """, Long.class, blockedTable);
            if (!threads.isEmpty()) return threads.get(0);
            try {
                TimeUnit.MILLISECONDS.sleep(20);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for the MySQL row lock", interrupted);
            }
        }
        throw new AssertionError("No MySQL wait for the held row in " + blockedTable);
    }

    @Test
    void claimValidatesMissingOrOversizedEventIdsBeforeLookingUpTheGun() {
        for (String eventId : Arrays.asList(null, "", "  ", "x".repeat(65), SUPPLEMENTARY_CHARACTER.repeat(65))) {
            for (long gunId : List.of(FIRST, MISSING_GUN)) {
                assertBadEvent(() -> tx().executeWithoutResult(status -> facade.claimGun(gunId, eventId, ACTOR)));
            }
        }
        assertEquals(404, assertThrows(AssetException.class,
                () -> tx().execute(status -> facade.claimGun(MISSING_GUN, "valid-request", ACTOR))).status());
        assertFixtureHasNoStateWrites();
    }

    @Test
    void refreshValidatesSourceBeforeLookingUpTheGun() {
        for (String source : Arrays.asList(null, "", "  ", "UNKNOWN", "monitoring")) {
            for (long gunId : List.of(FIRST, MISSING_GUN)) {
                assertBadEvent(() -> tx().executeWithoutResult(status ->
                        facade.refreshAvailability(gunId, source, "valid-refresh-event", ACTOR)));
            }
        }
        assertEquals(404, assertThrows(AssetException.class, () -> tx().execute(status ->
                facade.refreshAvailability(MISSING_GUN, "MONITORING", "valid-refresh-event", ACTOR))).status());
        assertFixtureHasNoStateWrites();
    }

    @Test
    void claimPersistsAndReplaysSixtyFourCharacterEventIds() {
        assertClaimReplayAtLengthLimit(FIRST, "x".repeat(64));
        assertClaimReplayAtLengthLimit(SECOND, SUPPLEMENTARY_CHARACTER.repeat(64));
        assertDeviceStates("OCCUPIED", "OCCUPIED", "OCCUPIED");
        assertEquals(2L, count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id IN (900001,900002)"));
        assertEquals(1L, count("SELECT COUNT(*) FROM pile_status_history WHERE pile_id=900001"));
        assertEquals(2L, count("SELECT COUNT(*) FROM asset_event_receipt WHERE gun_id IN (900001,900002)"));
    }

    private void assertBadEvent(Executable call) {
        AssetException rejected = assertThrows(AssetException.class, call);
        assertEquals(400, rejected.status());
        assertEquals("VALIDATION_ERROR", rejected.code());
    }

    private void assertFixtureHasNoStateWrites() {
        assertDeviceStates("IDLE", "IDLE", "IDLE");
        assertEquals(List.of(0L, 0L), jdbc.queryForList(
                "SELECT version FROM charging_gun WHERE id IN (?,?) ORDER BY id", Long.class, FIRST, SECOND));
        assertEquals(0L, jdbc.queryForObject("SELECT version FROM charging_pile WHERE id=?", Long.class, PILE));
        assertEquals(0L, count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id IN (900001,900002)"));
        assertEquals(0L, count("SELECT COUNT(*) FROM pile_status_history WHERE pile_id=900001"));
        assertEquals(0L, count("SELECT COUNT(*) FROM asset_event_receipt WHERE gun_id IN (900001,900002) OR pile_id=900001"));
    }

    private void assertClaimReplayAtLengthLimit(long gunId, String eventId) {
        GunContext original = tx().execute(status -> facade.claimGun(gunId, eventId, ACTOR));
        assertEquals(gunId, original.gunId());
        assertEquals(original, tx().execute(status -> facade.claimGun(gunId, eventId, ACTOR)));
        assertEquals(eventId, jdbc.queryForObject(
                "SELECT source_event_id FROM asset_event_receipt WHERE gun_id=? AND operation='CLAIM'", String.class, gunId));
        assertEquals(eventId, jdbc.queryForObject(
                "SELECT source_event_id FROM gun_status_history WHERE gun_id=?", String.class, gunId));
    }

    @ParameterizedTest(name = "{0} {1}, pile-wide={2}")
    @CsvSource({
            "DISPLAY_FAULT, INFO, false", "DISPLAY_FAULT, INFO, true",
            "TEMP_HIGH, WARNING, false", "TEMP_HIGH, WARNING, true",
            "TEMP_HIGH, MAJOR, false", "TEMP_HIGH, MAJOR, true",
            "TEMP_HIGH, CRITICAL, false", "TEMP_HIGH, CRITICAL, true"
    })
    void alarmSeverityControlsWhetherTheAffectedScopeCanCharge(String code, String level, boolean pileWide) {
        boolean blocking = Set.of("MAJOR", "CRITICAL").contains(level);
        jdbc.update("INSERT INTO alarm_rule(id,alarm_code,alarm_name,alarm_level,response_minutes,"
                + "escalate_after_minutes,recovery_check_minutes) VALUES(900001,?,'A severity fixture','MAJOR',10,30,5)", code);
        // Keep the current rule MAJOR to verify that the alarm's captured severity governs availability.
        alarm(pileWide ? null : FIRST, code, 900001, level);
        String firstReason = blocking ? "DEVICE_FAULT" : null;
        String secondReason = blocking && pileWide ? "DEVICE_FAULT" : null;
        assertDeviceStates("IDLE", "IDLE", "IDLE");
        assertAvailability(FIRST, firstReason);
        assertAvailability(SECOND, secondReason);

        tx().executeWithoutResult(status ->
                facade.refreshAvailability(FIRST, "MONITORING", "severity-refresh", ACTOR));
        assertDeviceStates(blocking ? "FAULT" : "IDLE", blocking && pileWide ? "FAULT" : "IDLE",
                blocking ? "FAULT" : "IDLE");
        assertAvailability(FIRST, firstReason);
        assertAvailability(SECOND, secondReason);
        assertEquals(blocking ? (pileWide ? 2L : 1L) : 0L,
                count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id IN (900001,900002)"));
        assertEquals(blocking ? 1L : 0L, count("SELECT COUNT(*) FROM pile_status_history WHERE pile_id=900001"));

        if (secondReason == null) {
            assertEquals(SECOND, tx().execute(status -> facade.claimGun(SECOND, "severity-sibling-claim", ACTOR)).gunId());
        } else {
            assertClaimRejected(SECOND, "severity-sibling-reject");
        }
        if (firstReason == null) {
            assertEquals(FIRST, tx().execute(status -> facade.claimGun(FIRST, "severity-target-claim", ACTOR)).gunId());
        } else {
            assertClaimRejected(FIRST, "severity-target-reject");
        }
    }

    @ParameterizedTest(name = "informational PILE_OFFLINE, pile-wide={0}")
    @ValueSource(booleans = {false, true})
    void offlineAlarmCategoryBlocksEvenAtInformationalSeverity(boolean pileWide) {
        alarm(pileWide ? null : FIRST, "PILE_OFFLINE", 1, "INFO");
        String siblingReason = pileWide ? "DEVICE_OFFLINE" : null;
        assertDeviceStates("IDLE", "IDLE", "IDLE");
        assertAvailability(FIRST, "DEVICE_OFFLINE");
        assertAvailability(SECOND, siblingReason);

        tx().executeWithoutResult(status ->
                facade.refreshAvailability(FIRST, "MONITORING", "offline-severity-refresh", ACTOR));
        assertDeviceStates("OFFLINE", pileWide ? "OFFLINE" : "IDLE", "OFFLINE");
        assertAvailability(FIRST, "DEVICE_OFFLINE");
        assertAvailability(SECOND, siblingReason);
        assertClaimRejected(FIRST, "offline-severity-target");
        if (pileWide) {
            assertClaimRejected(SECOND, "offline-severity-sibling");
        } else {
            assertEquals(SECOND, tx().execute(status -> facade.claimGun(SECOND, "offline-severity-sibling", ACTOR)).gunId());
        }
    }

    @Test
    void twoConcurrentClaimsHaveOneWinner() throws Exception {
        var workers = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            List<Callable<Boolean>> calls = new ArrayList<>();
            for (int index = 0; index < 2; index++) {
                final String event = "facade-race-" + index;
                calls.add(() -> {
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    try {
                        tx().execute(status -> facade.claimGun(FIRST,event,ACTOR));
                        return true;
                    } catch (AssetException rejected) {
                        assertEquals("GUN_UNAVAILABLE", rejected.code());
                        return false;
                    }
                });
            }
            var one = workers.submit(calls.get(0));
            var two = workers.submit(calls.get(1));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            int winners = (one.get(10, TimeUnit.SECONDS) ? 1 : 0) + (two.get(10, TimeUnit.SECONDS) ? 1 : 0);
            assertEquals(1, winners);
            assertEquals(1L, count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id=900001"));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void outerFailureRollsBackDeviceVersionHistoryAndReceipt() {
        assertThrows(IllegalStateException.class, () -> tx().execute(status -> {
            facade.claimGun(FIRST,"facade-rollback",ACTOR);
            throw new IllegalStateException("B order creation failed");
        }));
        assertFixtureHasNoStateWrites();
    }

    @Test
    void noopRefreshReceiptPreventsLaterReplayFromReapplyingDifferentFacts() {
        Map<String,Object> original = tx().execute(status ->
                facade.refreshAvailability(FIRST,"MONITORING","facade-noop",ACTOR));
        assertEquals("IDLE",original.get("status"));
        assertEquals(Boolean.TRUE,original.get("available"));
        assertEquals(0L,count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id=900001"));
        alarm(FIRST,"TEMP_HIGH_02",2);
        Map<String,Object> replay = tx().execute(status ->
                facade.refreshAvailability(FIRST,"MONITORING","facade-noop",ACTOR));
        assertEquals(original.get("id"),replay.get("id"));
        assertEquals(original.get("status"),replay.get("status"));
        assertEquals(original.get("available"),replay.get("available"));
        assertEquals("IDLE",state(FIRST));
        tx().execute(status -> facade.refreshAvailability(FIRST,"MONITORING","facade-fault",ACTOR));
        assertEquals("FAULT",state(FIRST));
        assertEquals("IDLE",state(SECOND));
        assertNull(facade.unavailableReason(SECOND));
    }

    @Test
    void refreshHonorsFaultOfflineAndActiveOrderPriority() {
        jdbc.update("INSERT INTO charging_order(order_no,user_id,vehicle_id,gun_id,station_id_snapshot,operator_id_snapshot,quota_period_start,start_time,status) VALUES('FACADE-ORDER',1,1,900001,900001,900001,'2026-11-01',?,'CHARGING')",
                utc(Instant.now()));
        tx().execute(status -> facade.refreshAvailability(FIRST,"BILLING","facade-order",ACTOR));
        assertEquals("OCCUPIED",state(FIRST));
        assertEquals("IDLE",state(SECOND));
        jdbc.update("UPDATE charging_pile SET last_heartbeat_at=? WHERE id=900001",
                utc(Instant.now().minusSeconds(121)));
        tx().execute(status -> facade.refreshAvailability(FIRST,"MONITORING","facade-offline",ACTOR));
        assertEquals("OFFLINE",state(FIRST));
        assertEquals("OFFLINE",state(SECOND));
        alarm(null,"TEMP_HIGH_02",2);
        tx().execute(status -> facade.refreshAvailability(FIRST,"MONITORING","facade-pile-fault",ACTOR));
        assertEquals("FAULT",state(FIRST));
        assertEquals("FAULT",state(SECOND));
    }

    @Test
    void heartbeatIsMonotoneAndDeviceParentIsVerified() {
        Instant old = Instant.now().minusSeconds(60);
        tx().execute(status -> { facade.recordHeartbeat(PILE,old); return null; });
        assertNull(facade.unavailableReason(FIRST));
        assertThrows(AssetException.class, () -> tx().execute(status ->
                facade.lockDeviceContext(PILE,1L)));
    }

    @Test
    void emptyOldPileCanBeRefreshedAndReplayed() {
        jdbc.update("DELETE FROM charging_gun WHERE pile_id=900001");
        jdbc.update("UPDATE charging_pile SET status='OCCUPIED' WHERE id=900001");
        Map<String,Object> refreshed=tx().execute(status ->
                facade.refreshPile(PILE,"ASSETS","facade-empty",ACTOR));
        assertEquals("IDLE",refreshed.get("status"));
        assertEquals(1L,count("SELECT COUNT(*) FROM pile_status_history WHERE pile_id=900001"));
        tx().execute(status -> facade.refreshPile(PILE,"ASSETS","facade-empty",ACTOR));
        assertEquals(1L,count("SELECT COUNT(*) FROM asset_event_receipt WHERE pile_id=900001"));
        assertEquals(1L,count("SELECT COUNT(*) FROM pile_status_history WHERE pile_id=900001"));
    }

    @Test
    void concurrentClaimsOnDifferentGunsOfTheSamePileBothSucceed() throws Exception {
        var workers = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            var first = workers.submit(() -> claimWithExistingSnapshot(FIRST, ready, start));
            var second = workers.submit(() -> claimWithExistingSnapshot(SECOND, ready, start));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(FIRST, first.get(10, TimeUnit.SECONDS).gunId());
            assertEquals(SECOND, second.get(10, TimeUnit.SECONDS).gunId());
            assertEquals("OCCUPIED", state(FIRST));
            assertEquals("OCCUPIED", state(SECOND));
            assertEquals(1L, count("SELECT COUNT(*) FROM pile_status_history WHERE pile_id=900001"));
        } finally {
            workers.shutdownNow();
        }
    }

    private GunContext claimWithExistingSnapshot(long gunId, CountDownLatch ready, CountDownLatch start) {
        return new TransactionTemplate(manager).execute(status -> {
            assertEquals("IDLE", state(gunId));
            ready.countDown();
            try {
                assertTrue(start.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
            return facade.claimGun(gunId, "facade-independent-" + gunId, ACTOR);
        });
    }

    @Test
    void billingReleasePreservesFaultAndOfflineAndKeepsHealthySiblingUsable() {
        var actor = new CurrentActor(41L, null, null, ACTOR.roles(), ACTOR.permissions(), true, Set.of());
        tx().executeWithoutResult(status -> billing.claimGun(FIRST, "bridge-claim", actor));
        alarm(FIRST, "TEMP_HIGH_02", 2L);
        tx().executeWithoutResult(status -> billing.refreshAvailability(FIRST, "billing", "bridge-fault", actor));
        assertEquals("FAULT", state(FIRST));
        assertEquals("FAULT", jdbc.queryForObject("SELECT status FROM charging_pile WHERE id=900001", String.class));
        assertNull(facade.unavailableReason(SECOND));
        assertEquals(SECOND, tx().execute(status -> billing.claimGun(SECOND, "bridge-sibling", actor)).gunId());

        jdbc.update("UPDATE charging_pile SET last_heartbeat_at=? WHERE id=900001",
                utc(Instant.now().minusSeconds(125)));
        tx().executeWithoutResult(status -> billing.refreshAvailability(SECOND, "billing", "bridge-offline", actor));
        assertEquals("OFFLINE", state(SECOND));
        assertEquals("FAULT", state(FIRST));
        assertEquals(0L, count("SELECT COUNT(*) FROM charging_gun g WHERE g.pile_id=900001 "
                + "AND g.status<>(SELECT h.new_status FROM gun_status_history h WHERE g.id=h.gun_id ORDER BY h.id DESC LIMIT 1)"));
    }

    @Test
    void delayedMonitoringEventCannotOverwriteNewerState() {
        Instant current = Instant.now().minusSeconds(1);
        alarm(FIRST, "TEMP_HIGH_02", 2L);
        tx().executeWithoutResult(status ->
                facade.refreshAvailability(FIRST, "MONITORING", "facade-new-timed", ACTOR, current));
        assertEquals("FAULT", state(FIRST));
        jdbc.update("DELETE FROM device_alarm WHERE gun_id=900001");

        tx().executeWithoutResult(status ->
                facade.refreshAvailability(FIRST, "MONITORING", "facade-late", ACTOR, current.minusSeconds(10)));
        assertEquals("FAULT", state(FIRST));
        assertEquals(1L, count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id=900001"));
        tx().executeWithoutResult(status ->
                facade.refreshAvailability(FIRST, "MONITORING", "facade-recovered", ACTOR, current.plusMillis(10)));
        assertEquals("IDLE", state(FIRST));
        assertEquals(2L, count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id=900001"));
    }

    @Test
    void offlineScanRechecksHeartbeatAndNewHeartbeatRecoversWithoutActiveAlarm() {
        Instant scan = Instant.now();
        jdbc.update("UPDATE charging_pile SET last_heartbeat_at=? WHERE id=900001", utc(scan.minusSeconds(125)));
        tx().executeWithoutResult(status -> facade.coordinatePileTimeout(PILE, scan, "facade-timeout"));
        assertEquals("OFFLINE", state(FIRST));
        assertEquals("OFFLINE", state(SECOND));
        tx().executeWithoutResult(status -> facade.recordHeartbeat(PILE, Instant.now()));
        assertEquals("IDLE", state(FIRST));
        assertEquals("IDLE", state(SECOND));
        tx().executeWithoutResult(status -> facade.coordinatePileTimeout(PILE, scan, "facade-stale-scan"));
        assertEquals("IDLE", state(FIRST));
        assertEquals(2L, count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id=900001"));
    }

    @Test
    void configuredThresholdControlsClaimRefreshScanAndHeartbeatRecovery() {
        Instant scan = Instant.now();
        jdbc.update("UPDATE charging_pile SET last_heartbeat_at=? WHERE id=?", utc(scan.minusSeconds(60)), PILE);
        try {
            setOfflineRule(90, true);
            assertNull(facade.unavailableReason(FIRST));
            assertTrue(availableInView(FIRST));
            assertEquals(FIRST, tx().execute(status -> facade.claimGun(FIRST, "threshold-claim", ACTOR)).gunId());
            tx().executeWithoutResult(status -> facade.refreshAvailability(FIRST, "BILLING", "threshold-release", ACTOR));

            setOfflineRule(30, true);
            assertEquals("DEVICE_OFFLINE", facade.unavailableReason(FIRST));
            assertFalse(availableInView(FIRST));
            assertClaimRejected(FIRST, "threshold-reject");
            assertEquals("IDLE", state(FIRST));

            var result = tx().execute(status -> facade.refreshAvailability(FIRST, "MONITORING", "threshold-refresh", ACTOR));
            assertEquals("OFFLINE", result.get("status"));
            assertEquals("OFFLINE", state(SECOND));

            setOfflineRule(90, true);
            tx().executeWithoutResult(status -> facade.refreshPile(PILE, "MONITORING", "threshold-pile", ACTOR));
            assertEquals("IDLE", state(FIRST));
            assertTrue(availableInView(FIRST));

            setOfflineRule(30, true);
            tx().executeWithoutResult(status ->
                    facade.coordinatePileTimeout(PILE, Instant.now(), "threshold-scan"));
            assertEquals("OFFLINE", state(FIRST));
            tx().executeWithoutResult(status -> facade.recordHeartbeat(PILE, scan.minusSeconds(45)));
            assertEquals("OFFLINE", state(FIRST));
            tx().executeWithoutResult(status -> facade.recordHeartbeat(PILE, Instant.now()));
            assertEquals("IDLE", state(FIRST));
            assertEquals("IDLE", state(SECOND));
            assertTrue(availableInView(FIRST));
            assertEquals(1L, count("SELECT COUNT(*) FROM asset_event_receipt WHERE pile_id=900001 "
                    + "AND source_event_id LIKE 'a-heartbeat-%' AND event_occurred_at IS NULL AND created_at IS NOT NULL"));
        } finally {
            setOfflineRule(120, true);
        }
    }

    @Test
    void disabledMissingOrInvalidRuleFailsClosedWithoutChangingStatusOrHistory() {
        try {
            setOfflineRule(120, false);
            assertUnconfiguredRuleBlocksOrders("disabled");
            setOfflineRule(null, true);
            assertUnconfiguredRuleBlocksOrders("null");
            jdbc.update("UPDATE alarm_rule SET alarm_code='PILE_OFFLINE_TEST' WHERE alarm_code='PILE_OFFLINE'");
            assertUnconfiguredRuleBlocksOrders("missing");

            alarm(FIRST, "TEMP_HIGH_02", 2L);
            jdbc.update("INSERT INTO charging_order(order_no,user_id,vehicle_id,gun_id,station_id_snapshot,"
                    + "operator_id_snapshot,quota_period_start,start_time,status) "
                    + "VALUES('FACADE-UNKNOWN-ORDER',1,1,?,900001,900001,'2026-11-01',?,'CHARGING')",
                    SECOND, utc(Instant.now()));
            var unknownGun = tx().execute(status ->
                    facade.refreshAvailability(FIRST, "MONITORING", "unconfigured-gun-fault", ACTOR));
            assertEquals("IDLE", unknownGun.get("status"));
            assertEquals("OFFLINE_RULE_UNAVAILABLE", unknownGun.get("unavailable_reason"));
            var unknownSibling = tx().execute(status ->
                    facade.refreshAvailability(SECOND, "BILLING", "unconfigured-gun-order", ACTOR));
            assertEquals("IDLE", unknownSibling.get("status"));
            assertEquals("OFFLINE_RULE_UNAVAILABLE", unknownSibling.get("unavailable_reason"));
            assertDeviceStates("IDLE", "IDLE", "IDLE");

            jdbc.update("UPDATE charging_pile SET last_heartbeat_at=? WHERE id=?",
                    utc(Instant.now().minusSeconds(180)), PILE);
            tx().executeWithoutResult(status ->
                    facade.coordinatePileTimeout(PILE, Instant.now(), "unconfigured-scan"));
            tx().executeWithoutResult(status -> facade.refreshPile(PILE, "ASSETS", "unconfigured-pile", ACTOR));
            tx().executeWithoutResult(status -> facade.recordHeartbeat(PILE, Instant.now()));
            assertDeviceStates("IDLE", "IDLE", "IDLE");
            assertEquals(0L, count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id IN (900001,900002)"));
            assertEquals(0L, count("SELECT COUNT(*) FROM pile_status_history WHERE pile_id=900001"));
            assertTrue(count("SELECT COUNT(*) FROM charging_pile WHERE id=900001 "
                    + "AND last_heartbeat_at >= UTC_TIMESTAMP(3) - INTERVAL 10 SECOND") > 0);
        } finally {
            jdbc.update("UPDATE alarm_rule SET alarm_code='PILE_OFFLINE' WHERE alarm_code='PILE_OFFLINE_TEST'");
            setOfflineRule(120, true);
        }
        jdbc.update("DELETE FROM device_alarm WHERE pile_id=? AND gun_id=?", PILE, FIRST);
        jdbc.update("DELETE FROM charging_order WHERE order_no='FACADE-UNKNOWN-ORDER'");
        assertAvailability(FIRST, null);
        assertAvailability(SECOND, null);
    }

    @Test
    void untimedReceiptDoesNotMakeLaterReceivedTimedEventLate() {
        Instant occurred = Instant.now().minusSeconds(15);
        tx().executeWithoutResult(status ->
                facade.refreshAvailability(FIRST, "MONITORING", "untimed-refresh", ACTOR));
        assertEquals(1L, count("SELECT COUNT(*) FROM asset_event_receipt "
                + "WHERE source_event_id='untimed-refresh' AND gun_id=900001 "
                + "AND event_occurred_at IS NULL AND created_at IS NOT NULL"));
        assertEquals("IDLE", state(FIRST));

        alarm(FIRST, "TEMP_HIGH_02", 2L);
        tx().executeWithoutResult(status ->
                facade.refreshAvailability(FIRST, "MONITORING", "timed-fault-after-untimed", ACTOR, occurred));
        assertEquals("FAULT", state(FIRST));
        assertEquals(1L, count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id=900001"));
        LocalDateTime persisted = jdbc.queryForObject(
                "SELECT event_occurred_at FROM asset_event_receipt WHERE source_event_id='timed-fault-after-untimed'",
                LocalDateTime.class);
        assertEquals(utc(occurred.truncatedTo(java.time.temporal.ChronoUnit.MILLIS)), persisted);
    }

    @Test
    void disabledGunFaultStillRollsUpWithoutBlockingHealthySibling() {
        jdbc.update("UPDATE charging_gun SET enabled=0 WHERE id=?", FIRST);
        alarm(FIRST, "TEMP_HIGH_02", 2L);
        tx().executeWithoutResult(status -> facade.refreshAvailability(FIRST, "MONITORING", "disabled-gun-fault", ACTOR));

        assertEquals("FAULT", state(FIRST));
        assertEquals("FAULT", jdbc.queryForObject("SELECT status FROM charging_pile WHERE id=?", String.class, PILE));
        assertEquals("DEVICE_DISABLED", facade.unavailableReason(FIRST));
        assertFalse(availableInView(FIRST));
        assertNull(facade.unavailableReason(SECOND));
        assertTrue(availableInView(SECOND));
        assertEquals(SECOND, tx().execute(status -> facade.claimGun(SECOND, "healthy-sibling", ACTOR)).gunId());
    }

    private void setOfflineRule(Integer seconds, boolean enabled) {
        assertEquals(1, jdbc.update("UPDATE alarm_rule SET offline_threshold_seconds=?,enabled=? WHERE alarm_code='PILE_OFFLINE'",
                seconds, enabled));
    }

    private boolean availableInView(long gunId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM v_available_charging_gun WHERE gun_id=?", Long.class, gunId) == 1L;
    }

    private void assertAvailability(long gunId, String reason) {
        assertEquals(reason, facade.unavailableReason(gunId));
        assertEquals(reason == null, availableInView(gunId));
    }

    private void assertDeviceStates(String first, String second, String pile) {
        assertEquals(first, state(FIRST));
        assertEquals(second, state(SECOND));
        assertEquals(pile, jdbc.queryForObject("SELECT status FROM charging_pile WHERE id=?", String.class, PILE));
    }

    private void assertClaimRejected(long gunId, String eventId) {
        AssetException rejected = assertThrows(AssetException.class,
                () -> tx().execute(status -> facade.claimGun(gunId, eventId, ACTOR)));
        assertEquals("GUN_UNAVAILABLE", rejected.code());
    }

    private void assertUnconfiguredRuleBlocksOrders(String label) {
        assertAvailability(FIRST, "OFFLINE_RULE_UNAVAILABLE");
        assertClaimRejected(FIRST, "invalid-rule-" + label);
    }

    private void alarm(Long gunId, String code, long rule) {
        alarm(gunId, code, rule, "MAJOR");
    }

    private void alarm(Long gunId, String code, long rule, String level) {
        jdbc.update("INSERT INTO device_alarm(alarm_code,rule_id,station_id_snapshot,pile_id,gun_id,alarm_level,"
                + "occurred_at,response_deadline,recovery_check_minutes,status) VALUES(?,?,900001,900001,?,?,?,?,5,'OPEN')",
                code, rule, gunId, level, utc(Instant.now().minusSeconds(5)), utc(Instant.now().plusSeconds(600)));
    }

    private String state(long gunId) {
        return jdbc.queryForObject("SELECT status FROM charging_gun WHERE id=?",String.class,gunId);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql,Long.class);
    }

    private static LocalDateTime utc(Instant time) {
        return LocalDateTime.ofInstant(time, ZoneOffset.UTC);
    }
}
