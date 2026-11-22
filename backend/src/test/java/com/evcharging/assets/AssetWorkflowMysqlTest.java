package com.evcharging.assets;

import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.service.AssetException;
import com.evcharging.assets.service.AssetWorkflowService;
import com.evcharging.assets.service.facade.AssetFacade;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=${assets.test.url}",
        "spring.datasource.username=root", "spring.datasource.password=${EV_ASSET_TEST_PASSWORD:}"
})
@EnabledIfSystemProperty(named = "assets.mysql.tests", matches = "true")
@Transactional(isolation = Isolation.READ_COMMITTED)
class AssetWorkflowMysqlTest {
    private static final long ID = 910001;
    private static final AssetActor APPLICANT = new AssetActor(41L, Set.of("OPS"),
            Set.of("assets:read", "assets:write", "assets:review"), true, Set.of());
    private static final AssetActor REVIEWER = new AssetActor(42L, Set.of("ADMIN"),
            Set.of("assets:read", "assets:write", "assets:review"), true, Set.of());
    @Autowired AssetWorkflowService workflow;
    @Autowired AssetFacade devices;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void fixture() {
        jdbc.update("INSERT INTO operator(id,operator_code,operator_name,enabled) VALUES(910001,'WF-OP','Workflow',1)");
        jdbc.update("INSERT INTO station(id,station_code,operator_id,station_name,address,longitude,latitude,parking_spaces,business_hours,parking_fee_standard,status) VALUES(910001,'WF-ST',910001,'Before','Test',0,0,2,'24h','Free','OPERATING')");
        jdbc.update("INSERT INTO charging_pile(id,pile_code,station_id,model,rated_power_kw,gun_capacity,communication_protocol,warranty_expires_on,status,enabled) VALUES(910001,'WF-P',910001,'Model',120,2,'OCPP','2030-01-01','OFFLINE',0)");
        jdbc.update("INSERT INTO charging_gun(id,gun_code,pile_id,gun_no,gun_type,interface_standard,max_power_kw,status,enabled,created_at) VALUES(910001,'WF-G',910001,1,'DC_FAST','GB/T',60,'OFFLINE',0,UTC_TIMESTAMP(3) - INTERVAL 1 DAY)");
    }

    private long request(String type, String operation, Map<String,Object> data) {
        return ((Number) workflow.createChange(Map.of("targetType",type,"targetId",String.valueOf(ID),
                "changeType",operation,"requestedData",data,"reason","Workflow test"),APPLICANT).get("id")).longValue();
    }

    private Map<String, Object> acceptanceBody(String result) {
        Instant accepted = Instant.now();
        return new HashMap<>(Map.of("protocolTestResult", result, "protocolTestedAt", accepted.minusSeconds(1).toString(),
                "acceptanceResult", result, "configSnapshot", Map.of("ratedPowerKw", "999.00"),
                "acceptedAt", accepted.toString(), "nameplateCheckResult", result, "interfaceCheckResult", result));
    }

    private void approve(String type, String operation) {
        workflow.reviewChange(request(type, operation, Map.of()), Map.of("decision", "APPROVE"), REVIEWER);
    }

    private void assertIdleRuntime() {
        assertEquals("IDLE", jdbc.queryForObject("SELECT status FROM charging_pile WHERE id=?", String.class, ID));
        assertEquals("IDLE", jdbc.queryForObject("SELECT status FROM charging_gun WHERE id=?", String.class, ID));
    }

    private long statusTransitions() {
        return jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM pile_status_history WHERE pile_id=?)"
                + " + (SELECT COUNT(*) FROM gun_status_history WHERE gun_id=?)", Long.class, ID, ID);
    }

    @Test
    void approvalUpdatesAssetAndRejectsRepeatedReview() {
        long id=request("STATION","MODIFY",Map.of("stationName","After"));
        Map<String,Object> result=workflow.reviewChange(id,Map.of("decision","APPROVE"),REVIEWER);
        assertEquals("APPLIED",result.get("status"));
        assertEquals("After",jdbc.queryForObject("SELECT station_name FROM station WHERE id=?",String.class,ID));
        assertEquals(42L,((Number)result.get("reviewer_account_id")).longValue());
        assertEquals(result.get("after_data"), workflow.detailChange(id, APPLICANT).get("after_data"));
        assertEquals("After", ((Map<?, ?>) result.get("after_data")).get("station_name"));
        assertEquals(409,assertThrows(AssetException.class,
                ()->workflow.reviewChange(id,Map.of("decision","APPROVE"),REVIEWER)).status());
    }

    @Test
    void rejectionNeedsCommentAndDoesNotChangeAsset() {
        long id=request("STATION","MODIFY",Map.of("stationName","After"));
        assertEquals(400,assertThrows(AssetException.class,
                ()->workflow.reviewChange(id,Map.of("decision","REJECT"),REVIEWER)).status());
        Map<String,Object> result=workflow.reviewChange(id,Map.of("decision","REJECT","comment","保持原档案"),REVIEWER);
        assertEquals("REJECTED",result.get("status"));
        assertNull(result.get("applied_at"));
        assertEquals("Before",jdbc.queryForObject("SELECT station_name FROM station WHERE id=?",String.class,ID));
    }

    @Test
    void selfReviewAndStaleSnapshotAreRejected() {
        long id=request("STATION","MODIFY",Map.of("stationName","After"));
        assertEquals(403,assertThrows(AssetException.class,
                ()->workflow.reviewChange(id,Map.of("decision","APPROVE"),APPLICANT)).status());
        jdbc.update("UPDATE station SET station_name='Changed elsewhere' WHERE id=?",ID);
        assertEquals(409,assertThrows(AssetException.class,
                ()->workflow.reviewChange(id,Map.of("decision","APPROVE"),REVIEWER)).status());
        assertEquals("PENDING",jdbc.queryForObject("SELECT status FROM asset_change_request WHERE id=?",String.class,id));
    }

    @Test
    void activeOrderBlocksDisablingAndPreservesPendingRequest() {
        long id=request("GUN","DISABLE",Map.of());
        jdbc.update("UPDATE charging_order SET gun_id=?,station_id_snapshot=?,operator_id_snapshot=?,status='CHARGING' WHERE id=1",ID,ID,ID);
        AssetException error=assertThrows(AssetException.class,
                ()->workflow.reviewChange(id,Map.of("decision","APPROVE"),REVIEWER));
        assertEquals("ACTIVE_ORDER_EXISTS",error.code());
        assertEquals("PENDING",jdbc.queryForObject("SELECT status FROM asset_change_request WHERE id=?",String.class,id));
    }

    @Test
    void acceptanceValidatesAndCreatesWithServerInspector() {
        Map<String,Object> body=acceptanceBody("PASS");
        Map<String,Object> result=workflow.createAcceptance(ID,body,APPLICANT);
        assertEquals(41L,((Number)result.get("inspector_account_id")).longValue());
        assertNotNull(result.get("notes"));
        Map<?, ?> snapshot = (Map<?, ?>) result.get("config_snapshot");
        assertEquals("120", snapshot.get("ratedPowerKw"));
        assertEquals("PASS", snapshot.get("nameplateCheckResult"));
        assertEquals(1, ((List<?>) snapshot.get("guns")).size());
        body.put("protocolTestResult","FAIL");
        assertEquals(400,assertThrows(AssetException.class,
                ()->workflow.createAcceptance(ID,body,APPLICANT)).status());
    }

    @Test
    void fieldAndRangeChecksRejectUnsafeMutations() {
        assertEquals(400,assertThrows(AssetException.class,
                ()->request("GUN","MODIFY",Map.of("status","IDLE"))).status());
        assertEquals(400,assertThrows(AssetException.class,
                ()->request("STATION","MODIFY",Map.of("latitude","91"))).status());
        assertEquals(400,assertThrows(AssetException.class,
                ()->request("GUN","MIGRATE",Map.of("pileId","1","gunNo",2))).status());
        long id=request("PILE","MODIFY",Map.of("ratedPowerKw","30.00"));
        assertEquals(400,assertThrows(AssetException.class,
                ()->workflow.reviewChange(id,Map.of("decision","APPROVE"),REVIEWER)).status());
    }

    @Test
    void listScopesTargetsAndHistoryTimeBounds() {
        request("STATION","MODIFY",Map.of("stationName","After"));
        var scope=new AssetActor(42L,Set.of("OPS"),Set.of("assets:read"),false,Set.of(ID));
        Map<String,Object> page=workflow.pageChanges(Map.of("targetType","STATION","targetId",String.valueOf(ID)),scope);
        assertEquals(1L,page.get("total"));
        var empty=new AssetActor(42L,Set.of("OPS"),Set.of("assets:read"),false,Set.of());
        assertEquals(0L,workflow.pageChanges(Map.of(),empty).get("total"));
        assertEquals(400,assertThrows(AssetException.class,()->workflow.pageHistory("GUN",ID,
                Map.of("from","2026-11-20T00:00:00Z","to","2026-11-19T00:00:00Z"),APPLICANT)).status());
    }

    @Test
    void enablingRequiresAcceptanceAndSnapshotRejectsSecrets() {
        long id=request("GUN","ENABLE",Map.of());
        assertEquals("ACCEPTANCE_REQUIRED",assertThrows(AssetException.class,
                ()->workflow.reviewChange(id,Map.of("decision","APPROVE"),REVIEWER)).code());
        Map<String, Object> body = acceptanceBody("PASS");
        body.put("configSnapshot", Map.of("password","must not persist"));
        assertEquals(400,assertThrows(AssetException.class,()->workflow.createAcceptance(ID,
                body,APPLICANT)).status());
    }

    @Test
    void failedAcceptanceAndRetrofitRequireANewPassBeforeEnabling() {
        long enable = request("PILE", "ENABLE", Map.of());
        jdbc.update("UPDATE charging_pile SET commissioned_on=UTC_DATE() WHERE id=?", ID);
        workflow.createAcceptance(ID, acceptanceBody("FAIL"), APPLICANT);
        assertEquals("ACCEPTANCE_REQUIRED", assertThrows(AssetException.class,
                () -> workflow.reviewChange(enable, Map.of("decision", "APPROVE"), REVIEWER)).code());
        workflow.createAcceptance(ID, acceptanceBody("PASS"), APPLICANT);
        workflow.reviewChange(enable, Map.of("decision", "APPROVE"), REVIEWER);

        long retrofitWhileEnabled = request("PILE", "RETROFIT", Map.of("communicationProtocol", "OCPP2"));
        assertThrows(AssetException.class,
                () -> workflow.reviewChange(retrofitWhileEnabled, Map.of("decision", "APPROVE"), REVIEWER));
        workflow.reviewChange(request("PILE", "DISABLE", Map.of()), Map.of("decision", "APPROVE"), REVIEWER);
        long retrofit = request("PILE", "RETROFIT", Map.of("communicationProtocol", "OCPP2"));
        workflow.reviewChange(retrofit, Map.of("decision", "APPROVE"), REVIEWER);
        long reenable = request("PILE", "ENABLE", Map.of());
        assertEquals("ACCEPTANCE_REQUIRED", assertThrows(AssetException.class,
                () -> workflow.reviewChange(reenable, Map.of("decision", "APPROVE"), REVIEWER)).code());
        workflow.createAcceptance(ID, acceptanceBody("PASS"), APPLICANT);
        assertEquals("APPLIED", workflow.reviewChange(reenable, Map.of("decision", "APPROVE"), REVIEWER).get("status"));
    }

    @Test
    void disablingAndReenablingOnlineAssetsOnlyChangesAvailability() {
        jdbc.update("UPDATE charging_pile SET commissioned_on=UTC_DATE() WHERE id=?", ID);
        workflow.createAcceptance(ID, acceptanceBody("PASS"), APPLICANT);
        devices.recordHeartbeat(ID, Instant.now());
        approve("PILE", "ENABLE");
        approve("GUN", "ENABLE");
        assertIdleRuntime();
        assertNull(devices.unavailableReason(ID));
        long historyBefore = statusTransitions();

        approve("GUN", "DISABLE");
        assertIdleRuntime();
        assertEquals("DEVICE_DISABLED", devices.unavailableReason(ID));
        approve("GUN", "ENABLE");
        assertNull(devices.unavailableReason(ID));

        approve("PILE", "DISABLE");
        assertIdleRuntime();
        assertEquals("DEVICE_DISABLED", devices.unavailableReason(ID));
        approve("PILE", "ENABLE");
        assertIdleRuntime();
        assertNull(devices.unavailableReason(ID));
        assertEquals(historyBefore, statusTransitions());
    }

    @Test
    void migrationBlocksChargingAndPreservesOriginalOrderAttribution() {
        long migration = request("PILE", "MIGRATE", Map.of("stationId", "2"));
        jdbc.update("INSERT INTO charging_order(order_no,user_id,vehicle_id,gun_id,station_id_snapshot,"
                + "operator_id_snapshot,quota_period_start,start_time,status) "
                + "VALUES('WF-MIGRATE',1,1,?,?,?,'2026-11-01',UTC_TIMESTAMP(3),'CHARGING')", ID, ID, ID);
        assertEquals("ACTIVE_ORDER_EXISTS", assertThrows(AssetException.class,
                () -> workflow.reviewChange(migration, Map.of("decision", "APPROVE"), REVIEWER)).code());
        jdbc.update("UPDATE charging_order SET status='PENDING_PAYMENT',end_time=UTC_TIMESTAMP(3) WHERE order_no='WF-MIGRATE'");
        workflow.reviewChange(migration, Map.of("decision", "APPROVE"), REVIEWER);
        assertEquals(2L, jdbc.queryForObject("SELECT station_id FROM charging_pile WHERE id=?", Long.class, ID));
        assertEquals(ID, jdbc.queryForObject(
                "SELECT station_id_snapshot FROM charging_order WHERE order_no='WF-MIGRATE'", Long.class));
        assertEquals(ID, jdbc.queryForObject(
                "SELECT operator_id_snapshot FROM charging_order WHERE order_no='WF-MIGRATE'", Long.class));
    }

    @Test
    void pileRetirementRetainsGunRecordsAndPreventsReenable() {
        devices.recordHeartbeat(ID, Instant.now());
        assertIdleRuntime();
        long historyBefore = statusTransitions();
        long retirement = request("PILE", "RETIRE", Map.of());
        workflow.reviewChange(retirement, Map.of("decision", "APPROVE"), REVIEWER);
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM charging_gun WHERE id=? AND retired_at IS NOT NULL AND enabled=0", Integer.class, ID));
        assertIdleRuntime();
        assertNotNull(devices.unavailableReason(ID));
        assertEquals(historyBefore, statusTransitions());
        long enable = request("PILE", "ENABLE", Map.of());
        assertEquals("INVALID_STATE_TRANSITION", assertThrows(AssetException.class,
                () -> workflow.reviewChange(enable, Map.of("decision", "APPROVE"), REVIEWER)).code());
    }

    @Test
    void historyRangeIsLeftClosedRightOpen() {
        jdbc.update("INSERT INTO gun_status_history(gun_id,old_status,new_status,occurred_at,source_module,source_event_id,reason) VALUES(910001,'OFFLINE','IDLE','2026-11-01 00:00:00','ASSETS','WF-H1','Test')");
        jdbc.update("INSERT INTO gun_status_history(gun_id,old_status,new_status,occurred_at,source_module,source_event_id,reason) VALUES(910001,'IDLE','OFFLINE','2026-11-02 00:00:00','ASSETS','WF-H2','Test')");
        Map<String,Object> page=workflow.pageHistory("GUN",ID,
                Map.of("from","2026-11-01T00:00:00Z","to","2026-11-02T00:00:00Z"),APPLICANT);
        assertEquals(1L,page.get("total"));
        assertEquals(2L, workflow.pageHistory("GUN", ID, Map.of("sourceModule", "ASSETS"), APPLICANT).get("total"));
        assertEquals(0L, workflow.pageHistory("GUN", ID, Map.of("sourceModule", "BILLING"), APPLICANT).get("total"));
    }

    @Test
    void normalHeartbeatAndStateChangesDoNotInvalidateUnrelatedRemarkRequest() {
        long id=request("PILE","MODIFY",Map.of("remark","New remark"));
        jdbc.update("UPDATE charging_pile SET last_heartbeat_at=UTC_TIMESTAMP(3),status='IDLE',version=version+1 WHERE id=?",ID);
        Map<String,Object> result=workflow.reviewChange(id,Map.of("decision","APPROVE"),REVIEWER);
        assertEquals("APPLIED",result.get("status"));
        assertEquals("New remark",jdbc.queryForObject("SELECT remark FROM charging_pile WHERE id=?",String.class,ID));
    }

    @Test
    void publicReadersCannotReadAcceptanceConfigurationsOrAuditHistory() {
        var owner=new AssetActor(1L,Set.of("OWNER"),Set.of("assets:read"),false,Set.of());
        assertEquals(403,assertThrows(AssetException.class,
                ()->workflow.pageAcceptances(ID,Map.of(),owner)).status());
        assertEquals(403,assertThrows(AssetException.class,
                ()->workflow.pageHistory("GUN",ID,Map.of(),owner)).status());
    }
}
