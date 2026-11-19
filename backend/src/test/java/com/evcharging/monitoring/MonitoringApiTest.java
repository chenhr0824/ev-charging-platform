package com.evcharging.monitoring;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * HTTP 层：按《业务接口规范》5 节的路径与错误码验证。
 * addFilters=false 关闭 Security，登录与 RBAC 由 D 提供。
 */
@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@Transactional
class MonitoringApiTest {
    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> env("TEST_DB_URL",
                "jdbc:mysql://localhost:3306/ev_charging?useSSL=false&allowPublicKeyRetrieval=true"
                        + "&serverTimezone=Asia/Shanghai&characterEncoding=UTF-8"));
        registry.add("spring.datasource.username", () -> env("TEST_DB_USER", "ev_charging_dev"));
        registry.add("spring.datasource.password", () -> env("TEST_DB_PASSWORD", "ev2026dev"));
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    /** 受派人：统一数据中工单 11-20 的 assignee 是 41。 */
    private static final String ACTOR = "41";
    /** 派单人：43 是 OPS，符合规范「OPS 可派单」。 */
    private static final String DISPATCHER = "43";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    /** 统一数据时间线在未来，业务动作取当前时刻，需先把基准前移。 */
    @org.junit.jupiter.api.BeforeEach
    void alignTimeline() {
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        jdbc.update("UPDATE device_alarm SET occurred_at = ?, response_deadline = ? "
                + "WHERE id BETWEEN 11 AND 20", now.minusHours(3), now.minusHours(2));
        jdbc.update("UPDATE maintenance_work_order SET assigned_at = ?, accepted_at = NULL, "
                + "arrived_at = NULL, repaired_at = NULL, verified_at = NULL, closed_at = NULL, "
                + "status = 'ASSIGNED' WHERE id BETWEEN 11 AND 20", now.minusHours(1));
    }

    @Test
    void listAlarmsReturnsPagedEnvelope() throws Exception {
        mvc.perform(get("/api/alarms").param("page", "1").param("pageSize", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.pageSize").value(5))
                .andExpect(jsonPath("$.data.total").value(20))
                .andExpect(jsonPath("$.data.items").isArray());
    }

    @Test
    void idsAreSerializedAsStrings() throws Exception {
        mvc.perform(get("/api/alarms").param("pageSize", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").isString())
                .andExpect(jsonPath("$.data.items[0].pileId").isString());
    }

    @Test
    void listAlarmsFiltersByStatus() throws Exception {
        mvc.perform(get("/api/alarms").param("status", "OPEN").param("pageSize", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(10))
                .andExpect(jsonPath("$.data.items[0].status").value("OPEN"));
    }

    @Test
    void alarmDetailIsFlatAlarmNotWrapper() throws Exception {
        mvc.perform(get("/api/alarms/11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("11"))
                .andExpect(jsonPath("$.data.alarmCode").value("TEMP_HIGH_11"))
                .andExpect(jsonPath("$.data.status").value("OPEN"))
                .andExpect(jsonPath("$.data.activeAlarmKey").doesNotExist())
                .andExpect(jsonPath("$.data.createdAt").doesNotExist());
    }

    @Test
    void alarmDetailReturns404() throws Exception {
        mvc.perform(get("/api/alarms/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void alarmEventsArePaged() throws Exception {
        mvc.perform(get("/api/alarms/11/events").param("pageSize", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.total").isNumber());
    }

    @Test
    void acknowledgeUsesCommentBody() throws Exception {
        mvc.perform(post("/api/alarms/11/acknowledge")
                        .header("X-Actor-Account-Id", ACTOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"HTTP 确认\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"));
    }

    @Test
    void acknowledgeTwiceReturns409StateConflict() throws Exception {
        String body = "{\"comment\":\"第一次\"}";
        mvc.perform(post("/api/alarms/12/acknowledge").header("X-Actor-Account-Id", ACTOR)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mvc.perform(post("/api/alarms/12/acknowledge").header("X-Actor-Account-Id", ACTOR)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
    }

    @Test
    void createWorkOrderReturns409WhenActiveOrderExists() throws Exception {
        mvc.perform(post("/api/alarms/11/work-orders")
                        .header("X-Actor-Account-Id", DISPATCHER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeAccountId\":41}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_WORK_ORDER_EXISTS"));
    }

    @Test
    void createWorkOrderValidatesBody() throws Exception {
        mvc.perform(post("/api/alarms/19/work-orders")
                        .header("X-Actor-Account-Id", DISPATCHER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void workOrderAcceptSucceeds() throws Exception {
        mvc.perform(post("/api/work-orders/11/accept")
                        .header("X-Actor-Account-Id", ACTOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"接单\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"));
    }

    @Test
    void workOrderAcceptByOtherAccountReturns403() throws Exception {
        mvc.perform(post("/api/work-orders/11/accept")
                        .header("X-Actor-Account-Id", "50")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void workOrderArriveBeforeAcceptReturns409() throws Exception {
        mvc.perform(post("/api/work-orders/13/arrive")
                        .header("X-Actor-Account-Id", ACTOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
    }

    @Test
    void workOrderCancelRequiresReason() throws Exception {
        mvc.perform(post("/api/work-orders/14/cancel")
                        .header("X-Actor-Account-Id", ACTOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void workOrderEventsArePaged() throws Exception {
        mvc.perform(get("/api/work-orders/11/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());
    }

    @Test
    void alarmRulesArePaged() throws Exception {
        mvc.perform(get("/api/alarm-rules").param("enabled", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(20));
    }

    @Test
    void readingsAcceptGunFilterAndIsoTime() throws Exception {
        mvc.perform(get("/api/monitor-readings")
                        .param("pileId", "1")
                        .param("from", "2026-12-01T00:00:00")
                        .param("to", "2026-12-05T00:00:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").isNumber());
    }

    @Test
    void ingestReadingReturns201() throws Exception {
        mvc.perform(post("/api/monitor-readings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pileId\":1,\"collectedAt\":\"2027-03-01T02:00:00\","
                                + "\"outputVoltageV\":\"400.00\",\"powerKw\":\"20.00\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.pileId").value("1"));
    }

    @Test
    void heartbeatUpdatesPile() throws Exception {
        mvc.perform(post("/api/piles/1/heartbeats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pileId").value("1"))
                .andExpect(jsonPath("$.data.lastHeartbeatAt").exists());
    }

    @Test
    void summaryReturnsSixCounters() throws Exception {
        mvc.perform(get("/api/monitoring/summary")
                        .param("from", "2026-11-01T00:00:00")
                        .param("to", "2026-12-31T00:00:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.alarmCount").value(20))
                .andExpect(jsonPath("$.data.openAlarmCount").value(10))
                .andExpect(jsonPath("$.data.closedWorkOrderCount").value(10));
    }

    @Test
    void activeAlarmsReturnsArray() throws Exception {
        mvc.perform(get("/api/alarms/active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].status").exists());
    }

    @Test
    void createAlarmRuleReturns201() throws Exception {
        mvc.perform(post("/api/alarm-rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alarmCode\":\"TEST_RULE_01\",\"alarmName\":\"测试规则\","
                                + "\"alarmLevel\":\"WARNING\",\"responseMinutes\":15,"
                                + "\"escalateAfterMinutes\":45,\"recoveryCheckMinutes\":10,"
                                + "\"enabled\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.alarmCode").value("TEST_RULE_01"))
                .andExpect(jsonPath("$.data.alarmLevel").value("WARNING"));
    }

    @Test
    void createAlarmRuleRejectsDuplicateCode() throws Exception {
        mvc.perform(post("/api/alarm-rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alarmCode\":\"PILE_OFFLINE\",\"alarmName\":\"重复\","
                                + "\"alarmLevel\":\"MAJOR\",\"responseMinutes\":10,"
                                + "\"escalateAfterMinutes\":30,\"recoveryCheckMinutes\":5}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALARM_RULE_EXISTS"));
    }

    @Test
    void createAlarmRuleValidatesNumericFields() throws Exception {
        mvc.perform(post("/api/alarm-rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alarmCode\":\"TEST_RULE_02\",\"alarmName\":\"负值\","
                                + "\"alarmLevel\":\"MAJOR\",\"responseMinutes\":-1,"
                                + "\"escalateAfterMinutes\":30,\"recoveryCheckMinutes\":5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void latestReadingsReturnsPileList() throws Exception {
        mvc.perform(get("/api/monitor-readings/latest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test
    void workOrderListIsPaged() throws Exception {
        mvc.perform(get("/api/work-orders").param("status", "ASSIGNED").param("pageSize", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageSize").value(5))
                .andExpect(jsonPath("$.data.total").value(10));
    }

    @Test
    void workOrderDetailReturnsEntityAnd404() throws Exception {
        mvc.perform(get("/api/work-orders/11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("11"))
                .andExpect(jsonPath("$.data.activeAlarmId").doesNotExist());

        mvc.perform(get("/api/work-orders/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void repairRequiresRepairResult() throws Exception {
        mvc.perform(post("/api/work-orders/11/repair")
                        .header("X-Actor-Account-Id", ACTOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void verifyStartsRecoveryCheckAndCloseRejectsTooEarly() throws Exception {
        String actor = "X-Actor-Account-Id";
        mvc.perform(post("/api/work-orders/17/accept").header(actor, ACTOR)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(post("/api/work-orders/17/arrive").header(actor, ACTOR)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(post("/api/work-orders/17/repair").header(actor, ACTOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repairResult\":\"已修复\",\"replacedParts\":\"风扇\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REPAIRED"));
        mvc.perform(post("/api/work-orders/17/verify").header(actor, ACTOR)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VERIFIED"));

        // 观察期 5 分钟未满，关闭应被拒绝
        mvc.perform(post("/api/work-orders/17/close").header(actor, ACTOR)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
    }

    @Test
    void summaryRequiresTimeRange() throws Exception {
        mvc.perform(get("/api/monitoring/summary"))
                .andExpect(status().isBadRequest());
    }
}
