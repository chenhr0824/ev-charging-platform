package com.evcharging.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.dto.ReadingIngestRequest;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
import com.evcharging.monitoring.entity.MonitorReading;
import com.evcharging.monitoring.service.AlarmService;
import com.evcharging.monitoring.service.MonitorReadingService;
import com.evcharging.monitoring.service.MonitoringException;
import com.evcharging.monitoring.service.WorkOrderService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * 告警与工单的服务层流程测试。整个类在事务中执行，结束时回滚，不污染 seed 数据。
 * 依赖 seed/monitoring.sql 的初始数据（告警 1 为 OPEN，告警 20 为 CLOSED）。
 */
@SpringBootTest
@Transactional
class AlarmWorkOrderFlowTest {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> env("TEST_DB_URL",
                "jdbc:mysql://localhost:3306/ev_charging?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=UTF-8"));
        registry.add("spring.datasource.username", () -> env("TEST_DB_USER", "ev_charging_dev"));
        registry.add("spring.datasource.password", () -> env("TEST_DB_PASSWORD", "ev2026dev"));
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    @Autowired
    private AlarmService alarmService;

    @Autowired
    private WorkOrderService workOrderService;

    @Autowired
    private MonitorReadingService readingService;

    @Test
    void acknowledgeMovesOpenAlarmToAcknowledged() {
        DeviceAlarm updated = alarmService.acknowledge(1L, 42L, "测试确认");
        assertThat(updated.getStatus()).isEqualTo("ACKNOWLEDGED");
        assertThat(updated.getAcknowledgedAt()).isNotNull();
    }

    @Test
    void acknowledgeTwiceIsRejected() {
        alarmService.acknowledge(1L, 42L, "第一次");
        assertThatThrownBy(() -> alarmService.acknowledge(1L, 42L, "第二次"))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("OPEN");
    }

    @Test
    void assignCreatesWorkOrderAndMovesAlarmToProcessing() {
        MaintenanceWorkOrder order = workOrderService.assign(4L, 42L, 1L, "WO-TEST-001", "测试派单");
        assertThat(order.getStatus()).isEqualTo("ASSIGNED");
        assertThat(order.getActiveAlarmId()).isEqualTo(4L);

        DeviceAlarm alarm = alarmService.detail(4L).alarm();
        assertThat(alarm.getStatus()).isEqualTo("PROCESSING");
        assertThat(alarm.getAcknowledgedAt()).isNotNull();
    }

    @Test
    void assignTwiceForSameAlarmIsRejected() {
        workOrderService.assign(5L, 42L, 1L, "WO-TEST-002", null);
        assertThatThrownBy(() -> workOrderService.assign(5L, 42L, 1L, "WO-TEST-003", null))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("活动工单");
    }

    @Test
    void assignToClosedAlarmIsRejected() {
        assertThatThrownBy(() -> workOrderService.assign(20L, 42L, 1L, "WO-TEST-004", null))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("已恢复或已关闭");
    }

    @Test
    void workOrderStatusMachineRejectsSkippingSteps() {
        MaintenanceWorkOrder order = workOrderService.assign(6L, 42L, 1L, "WO-TEST-005", null);
        // ASSIGNED 不能直接跳到 REPAIRED
        assertThatThrownBy(() -> workOrderService.transit(order.getId(), "REPAIRED", 42L, null, null))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("不允许");
    }

    @Test
    void workOrderFlowsThroughFullLifecycle() {
        MaintenanceWorkOrder order = workOrderService.assign(8L, 42L, 1L, "WO-TEST-006", null);
        Long id = order.getId();

        assertThat(workOrderService.transit(id, "ACCEPTED", 42L, null, null).getAcceptedAt()).isNotNull();
        assertThat(workOrderService.transit(id, "ARRIVED", 42L, null, null).getArrivedAt()).isNotNull();
        assertThat(workOrderService.transit(id, "REPAIRED", 42L, "已更换模块", null).getRepairedAt()).isNotNull();
        assertThat(workOrderService.transit(id, "VERIFIED", 43L, null, null).getVerifiedAt()).isNotNull();
        assertThat(workOrderService.transit(id, "CLOSED", 43L, null, null).getClosedAt()).isNotNull();

        MaintenanceWorkOrder done = workOrderService.page(null, null, "CLOSED", 1, 100)
                .items().stream().filter(w -> w.getId().equals(id)).findFirst().orElseThrow();
        assertThat(done.getActiveAlarmId()).isNull(); // 闭环后活动唯一键释放
    }

    @Test
    void verifiedVerifiesStartsRecoveryCheckOnAlarm() {
        MaintenanceWorkOrder order = workOrderService.assign(4L, 42L, 1L, "WO-TEST-007", null);
        workOrderService.transit(order.getId(), "ACCEPTED", 42L, null, null);
        workOrderService.transit(order.getId(), "ARRIVED", 42L, null, null);
        workOrderService.transit(order.getId(), "REPAIRED", 42L, null, null);
        workOrderService.transit(order.getId(), "VERIFIED", 43L, null, null);

        DeviceAlarm alarm = alarmService.detail(4L).alarm();
        assertThat(alarm.getRecoveryCheckStartedAt()).isNotNull();
    }

    @Test
    void readingIngestRejectsEmptyPayload() {
        ReadingIngestRequest empty = new ReadingIngestRequest(
                1001L, null, LocalDateTime.now(), null, null, null, null, null, null);
        assertThatThrownBy(() -> readingService.ingest(empty))
                .isInstanceOf(MonitoringException.class)
                .hasMessageContaining("测量值");
    }

    @Test
    void readingIngestPersistsAndIsQueryable() {
        LocalDateTime at = LocalDateTime.of(2026, 11, 17, 3, 0, 0);
        MonitorReading saved = readingService.ingest(new ReadingIngestRequest(
                1001L, null, at, new BigDecimal("750.00"), new BigDecimal("120.00"),
                new BigDecimal("80.00"), new BigDecimal("42.00"), 0, null));
        assertThat(saved.getPowerKw()).isEqualByComparingTo("80.00");

        PageResult<MonitorReading> page = readingService.page(1001L, at.minusMinutes(1),
                at.plusMinutes(1), 1, 10);
        assertThat(page.total()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void alarmPageFiltersByStatus() {
        PageResult<DeviceAlarm> page = alarmService.page(null, null, "OPEN", null, 1, 50);
        assertThat(page.items()).isNotEmpty();
        assertThat(page.items()).allMatch(a -> "OPEN".equals(a.getStatus()));
    }
}