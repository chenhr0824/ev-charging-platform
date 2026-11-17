package com.evcharging.monitoring;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
 * HTTP 层测试：验证 Controller、参数绑定、校验与异常映射。
 *
 * addFilters = false 关闭 Security 过滤器链 —— 登录与 RBAC 由 D 模块提供，
 * 本模块只负责业务接口本身，因此这里不注入会话也能测通。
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

    @Autowired
    private MockMvc mvc;

    @Test
    void listAlarmsReturnsPagedEnvelope() throws Exception {
        mvc.perform(get("/api/alarms").param("page", "1").param("pageSize", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.pageSize").value(5))
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.total").isNumber());
    }

    @Test
    void pageSizeIsCappedAt100() throws Exception {
        mvc.perform(get("/api/alarms").param("pageSize", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageSize").value(100));
    }

    @Test
    void listAlarmsFiltersByStatus() throws Exception {
        mvc.perform(get("/api/alarms").param("status", "OPEN").param("pageSize", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].status").value("OPEN"));
    }

    @Test
    void activeAlarmsReturnsArray() throws Exception {
        mvc.perform(get("/api/alarms/active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test
    void alarmDetailIncludesTimelineAndWorkOrders() throws Exception {
        mvc.perform(get("/api/alarms/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.alarm.id").value(1))
                .andExpect(jsonPath("$.data.events").isArray())
                .andExpect(jsonPath("$.data.workOrders").isArray());
    }

    @Test
    void alarmDetailReturns404WhenMissing() throws Exception {
        mvc.perform(get("/api/alarms/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void acknowledgeEndpointUpdatesAlarm() throws Exception {
        mvc.perform(post("/api/alarms/1/acknowledge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operatorAccountId\":42,\"note\":\"HTTP 测试确认\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"));
    }

    @Test
    void acknowledgeMissingOperatorReturns400() throws Exception {
        mvc.perform(post("/api/alarms/1/acknowledge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"缺 operatorAccountId\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void acknowledgeNonOpenAlarmReturns409() throws Exception {
        mvc.perform(post("/api/alarms/20/acknowledge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operatorAccountId\":42}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALARM_NOT_OPEN"));
    }

    @Test
    void assignCreatesWorkOrderWith201() throws Exception {
        mvc.perform(post("/api/work-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alarmId\":4,\"assigneeAccountId\":42,\"operatorAccountId\":1,"
                                + "\"workOrderNo\":\"WO-HTTP-001\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ASSIGNED"))
                .andExpect(jsonPath("$.data.activeAlarmId").value(4));
    }

    @Test
    void assignWithoutWorkOrderNoReturns400() throws Exception {
        mvc.perform(post("/api/work-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alarmId\":5,\"assigneeAccountId\":42,\"operatorAccountId\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void assignTwiceReturns409() throws Exception {
        String body = "{\"alarmId\":6,\"assigneeAccountId\":42,\"operatorAccountId\":1,"
                + "\"workOrderNo\":\"WO-HTTP-002\"}";
        mvc.perform(post("/api/work-orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/work-orders").contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("WO-HTTP-002", "WO-HTTP-003")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_WORK_ORDER_EXISTS"));
    }

    @Test
    void workOrderTransitUpdatesStatus() throws Exception {
        mvc.perform(patch("/api/work-orders/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\",\"operatorAccountId\":43}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CLOSED"));
    }

    @Test
    void illegalTransitReturns409() throws Exception {
        // 工单 1 当前是 VERIFIED，不允许直接跳到 ACCEPTED
        mvc.perform(patch("/api/work-orders/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\",\"operatorAccountId\":42}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
    }

    @Test
    void workOrderEventsReturnsTimeline() throws Exception {
        mvc.perform(get("/api/work-orders/1/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test
    void latestReadingsReturnsTenPiles() throws Exception {
        mvc.perform(get("/api/monitor-readings/latest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(10));
    }

    @Test
    void readingPageAcceptsIsoTimeParams() throws Exception {
        mvc.perform(get("/api/monitor-readings")
                        .param("pileId", "1001")
                        .param("from", "2026-11-01T00:00:00")
                        .param("to", "2026-11-02T00:00:00")
                        .param("pageSize", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").isNumber());
    }

    @Test
    void ingestReadingReturns201() throws Exception {
        mvc.perform(post("/api/monitor-readings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pileId\":1001,\"collectedAt\":\"2026-11-17T05:00:00\","
                                + "\"outputVoltageV\":750.5,\"powerKw\":80.2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.pileId").value(1001));
    }

    @Test
    void ingestEmptyReadingReturns400() throws Exception {
        mvc.perform(post("/api/monitor-readings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pileId\":1001,\"collectedAt\":\"2026-11-17T05:10:00\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPTY_READING"));
    }
}