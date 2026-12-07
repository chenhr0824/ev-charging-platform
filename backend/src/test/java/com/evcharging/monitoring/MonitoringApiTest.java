package com.evcharging.monitoring;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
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
@EnabledIfSystemProperty(named = "monitoring.mysql.tests", matches = "true")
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
        // 只有"未设置"才回落默认值；显式置空（如 root 无密码）保持原样
        return value == null ? fallback : value;
    }

    private static final long ACCOUNT_ID = 44L;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    /** 身份由 D 的 IdentityFacade 提供；这里给出持有 monitoring 权限的登录账号。 */
    @org.springframework.boot.test.mock.mockito.SpyBean
    private com.evcharging.membership.service.facade.IdentityFacade identityFacade;

    private void stubActor(long accountId) {
        com.evcharging.membership.dto.CurrentActor actor =
                new com.evcharging.membership.dto.CurrentActor(
                        accountId, null, null,
                        java.util.List.of("OPS"),
                        java.util.List.of("monitoring:read", "monitoring:manage"),
                        true, java.util.List.of());
        org.mockito.Mockito.doReturn(actor).when(identityFacade).currentActor();
    }

    /** 统一数据时间线在未来，业务动作取当前时刻，需先把基准前移。 */
    @org.junit.jupiter.api.BeforeEach
    void alignTimeline() {
        stubActor(ACCOUNT_ID);
        java.time.LocalDateTime now = com.evcharging.common.TimeSupport.toDatabase(java.time.Instant.now());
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
                .andExpect(jsonPath("$.data.total").value("20"))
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
        mvc.perform(get("/api/alarms").param("status", "PROCESSING").param("pageSize", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value("10"))
                .andExpect(jsonPath("$.data.items[0].status").value("PROCESSING"));
    }

    @Test
    void alarmDetailIsFlatAlarmNotWrapper() throws Exception {
        mvc.perform(get("/api/alarms/11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("11"))
                .andExpect(jsonPath("$.data.alarmCode").value("TEMP_HIGH_11"))
                .andExpect(jsonPath("$.data.status").value("PROCESSING"))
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
                .andExpect(jsonPath("$.data.total").isString());
    }

    @Test
    void acknowledgeUsesCommentBody() throws Exception {
        jdbc.update("UPDATE device_alarm SET status='OPEN', acknowledged_at=NULL WHERE id=?", 11);
        mvc.perform(post("/api/alarms/11/acknowledge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"HTTP 确认\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"));
    }

    @Test
    void acknowledgeTwiceReturns409StateConflict() throws Exception {
        jdbc.update("UPDATE device_alarm SET status='OPEN', acknowledged_at=NULL WHERE id=?", 12);
        String body = "{\"comment\":\"第一次\"}";
        mvc.perform(post("/api/alarms/12/acknowledge").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mvc.perform(post("/api/alarms/12/acknowledge").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
    }

    @Test
    void createWorkOrderReturns409WhenActiveOrderExists() throws Exception {
        mvc.perform(post("/api/alarms/11/work-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeAccountId\":44}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_WORK_ORDER_EXISTS"));
    }

    @Test
    void createWorkOrderValidatesBody() throws Exception {
        mvc.perform(post("/api/alarms/19/work-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void workOrderAcceptSucceeds() throws Exception {
        mvc.perform(post("/api/work-orders/11/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"接单\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"));
    }


    @Test
    void workOrderArriveBeforeAcceptReturns409() throws Exception {
        mvc.perform(post("/api/work-orders/13/arrive")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
    }

    @Test
    void workOrderCancelRequiresReason() throws Exception {
        mvc.perform(post("/api/work-orders/14/cancel")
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
                .andExpect(jsonPath("$.data.total").value("20"));
    }

    @Test
    void readingsAcceptGunFilterAndIsoTime() throws Exception {
        mvc.perform(get("/api/monitor-readings")
                        .param("pileId", "1")
                        .param("from", "2026-11-01T00:00:00+08:00")
                        .param("to", "2026-11-05T00:00:00+08:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").isString());
    }

    @Test
    void ingestReadingReturns201() throws Exception {
        mvc.perform(post("/api/monitor-readings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pileId\":1,\"collectedAt\":\"2027-03-01T02:00:00+08:00\","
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
        // 其他用例把活动记录前移到当前时间；统计窗口必须同时覆盖原样例和本次时间线。
        var from = jdbc.queryForObject("SELECT MIN(t) FROM (SELECT occurred_at t FROM device_alarm UNION ALL SELECT assigned_at FROM maintenance_work_order) times",
                java.time.LocalDateTime.class).minusSeconds(1).atOffset(java.time.ZoneOffset.UTC).toString();
        var to = jdbc.queryForObject("SELECT MAX(t) FROM (SELECT occurred_at t FROM device_alarm UNION ALL SELECT assigned_at FROM maintenance_work_order) times",
                java.time.LocalDateTime.class).plusSeconds(1).atOffset(java.time.ZoneOffset.UTC).toString();
        mvc.perform(get("/api/monitoring/summary")
                        .param("from", from)
                        .param("to", to))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.alarmCount").value("20"))
                .andExpect(jsonPath("$.data.openAlarmCount").value("10"))
                .andExpect(jsonPath("$.data.closedWorkOrderCount").value("10"));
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
                .andExpect(jsonPath("$.data.total").value("10"));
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
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void verifyStartsRecoveryCheckAndCloseRejectsTooEarly() throws Exception {
        mvc.perform(post("/api/work-orders/17/accept").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(post("/api/work-orders/17/arrive").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(post("/api/work-orders/17/repair").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repairResult\":\"已修复\",\"replacedParts\":\"风扇\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REPAIRED"));
        mvc.perform(post("/api/work-orders/17/verify").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VERIFIED"));

        // 观察期 5 分钟未满，关闭应被拒绝
        mvc.perform(post("/api/work-orders/17/close").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
    }

    @Test
    void summaryRequiresTimeRange() throws Exception {
        mvc.perform(get("/api/monitoring/summary"))
                .andExpect(status().isBadRequest());
    }
}
