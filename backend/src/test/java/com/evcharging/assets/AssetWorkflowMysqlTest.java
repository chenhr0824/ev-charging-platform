package com.evcharging.assets;

import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.service.AssetException;
import com.evcharging.assets.service.AssetWorkflowService;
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
        "spring.datasource.username=root", "spring.datasource.password="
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
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void fixture() {
        jdbc.update("INSERT INTO operator(id,operator_code,operator_name,enabled) VALUES(910001,'WF-OP','Workflow',1)");
        jdbc.update("INSERT INTO station(id,station_code,operator_id,station_name,address,longitude,latitude,parking_spaces,business_hours,parking_fee_standard,status) VALUES(910001,'WF-ST',910001,'Before','Test',0,0,2,'24h','Free','OPERATING')");
        jdbc.update("INSERT INTO charging_pile(id,pile_code,station_id,model,rated_power_kw,gun_capacity,communication_protocol,warranty_expires_on,status,enabled) VALUES(910001,'WF-P',910001,'Model',120,2,'OCPP','2030-01-01','OFFLINE',0)");
        jdbc.update("INSERT INTO charging_gun(id,gun_code,pile_id,gun_no,gun_type,interface_standard,max_power_kw,status,enabled) VALUES(910001,'WF-G',910001,1,'DC_FAST','GB/T',60,'OFFLINE',0)");
    }

    private long request(String type, String operation, Map<String,Object> data) {
        return ((Number) workflow.createChange(Map.of("targetType",type,"targetId",String.valueOf(ID),
                "changeType",operation,"requestedData",data,"reason","Workflow test"),APPLICANT).get("id")).longValue();
    }

    @Test
    void approvalUpdatesAssetAndRejectsRepeatedReview() {
        long id=request("STATION","MODIFY",Map.of("stationName","After"));
        Map<String,Object> result=workflow.reviewChange(id,Map.of("decision","APPROVE"),REVIEWER);
        assertEquals("APPLIED",result.get("status"));
        assertEquals("After",jdbc.queryForObject("SELECT station_name FROM station WHERE id=?",String.class,ID));
        assertEquals(42L,((Number)result.get("reviewer_account_id")).longValue());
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
        String accepted=java.time.Instant.now().minusSeconds(1).toString();
        Map<String,Object> body=new HashMap<>(Map.of("protocolTestResult","PASS","protocolTestedAt",accepted,
                "acceptanceResult","PASS","configSnapshot",Map.of("ratedPowerKw","120.00"),"acceptedAt",accepted));
        Map<String,Object> result=workflow.createAcceptance(ID,body,APPLICANT);
        assertEquals(41L,((Number)result.get("inspector_account_id")).longValue());
        assertNotNull(result.get("notes"));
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
        String accepted=java.time.Instant.now().minusSeconds(1).toString();
        assertEquals(400,assertThrows(AssetException.class,()->workflow.createAcceptance(ID,
                Map.of("protocolTestResult","PASS","protocolTestedAt",accepted,"acceptanceResult","PASS",
                        "configSnapshot",Map.of("password","must not persist"),"acceptedAt",accepted),APPLICANT)).status());
    }

    @Test
    void historyRangeIsLeftClosedRightOpen() {
        jdbc.update("INSERT INTO gun_status_history(gun_id,old_status,new_status,occurred_at,source_module,source_event_id,reason) VALUES(910001,'OFFLINE','IDLE','2026-11-01 00:00:00','ASSETS','WF-H1','Test')");
        jdbc.update("INSERT INTO gun_status_history(gun_id,old_status,new_status,occurred_at,source_module,source_event_id,reason) VALUES(910001,'IDLE','OFFLINE','2026-11-02 00:00:00','ASSETS','WF-H2','Test')");
        Map<String,Object> page=workflow.pageHistory("GUN",ID,
                Map.of("from","2026-11-01T00:00:00Z","to","2026-11-02T00:00:00Z"),APPLICANT);
        assertEquals(1L,page.get("total"));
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
