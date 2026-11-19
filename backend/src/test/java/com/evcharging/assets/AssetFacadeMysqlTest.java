package com.evcharging.assets;

import com.evcharging.assets.dto.GunContext;
import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.service.AssetException;
import com.evcharging.assets.service.facade.AssetFacade;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;

/** Runs against an isolated initialized MySQL schema supplied by the acceptance harness. */
@SpringBootTest(properties = {
        "spring.datasource.url=${assets.test.url}",
        "spring.datasource.username=root",
        "spring.datasource.password="
})
@EnabledIfSystemProperty(named = "assets.mysql.tests", matches = "true")
class AssetFacadeMysqlTest {
    private static final long PILE = 900001;
    private static final long FIRST = 900001;
    private static final long SECOND = 900002;
    private static final AssetActor ACTOR = new AssetActor(41L, Set.of("ADMIN"),
            Set.of("assets:read", "assets:write", "assets:review", "orders:self", "monitoring:manage"),
            true, Set.of());
    @Autowired AssetFacade facade;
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
                    gun, "FACADE-G"+gun, gun == FIRST ? 1 : 2, past);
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
                () -> tx().execute(status -> facade.claimGun(SECOND,"facade-claim",ACTOR)));
        assertEquals("IDEMPOTENCY_CONFLICT", collision.code());
        assertEquals("IDLE", state(SECOND));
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
        assertEquals("IDLE", state(FIRST));
        assertEquals(0L, count("SELECT version FROM charging_gun WHERE id=900001"));
        assertEquals(0L, count("SELECT COUNT(*) FROM gun_status_history WHERE gun_id=900001"));
        assertEquals(0L, count("SELECT COUNT(*) FROM asset_event_receipt WHERE gun_id=900001"));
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

    private void alarm(Long gunId, String code, long rule) {
        jdbc.update("INSERT INTO device_alarm(alarm_code,rule_id,station_id_snapshot,pile_id,gun_id,alarm_level,occurred_at,response_deadline,recovery_check_minutes,status) VALUES(?,?,900001,900001,?,'MAJOR',?,?,5,'OPEN')",
                code,rule,gunId,utc(Instant.now().minusSeconds(5)),utc(Instant.now().plusSeconds(600)));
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
