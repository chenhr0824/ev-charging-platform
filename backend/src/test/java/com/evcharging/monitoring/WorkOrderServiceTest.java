package com.evcharging.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.evcharging.common.TimeSupport;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.service.MonitoringException;
import com.evcharging.monitoring.service.WorkOrderService;
import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * 工单动作。统一数据：工单 11-20 为 ASSIGNED，受派人 44，对应告警 11-20 为 PROCESSING。
 * 所有动作只允许受派人（或已配置的 ADMIN）执行。
 */
@SpringBootTest
@EnabledIfSystemProperty(named = "monitoring.mysql.tests", matches = "true")
@Transactional
class WorkOrderServiceTest {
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

    /** 受派人身份（工单 11-20 的 assignee 是 44）。 */
    private static final com.evcharging.membership.dto.CurrentActor ACTOR =
            new com.evcharging.membership.dto.CurrentActor(
                    44L, null, null,
                    java.util.List.of("OPS"),
                    java.util.List.of("monitoring:read", "monitoring:manage"),
                    true, java.util.List.of());

    @Autowired
    private WorkOrderService workOrderService;

    @Autowired
    private DeviceAlarmMapper alarmMapper;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    /**
     * 统一数据的时间线在 2026-12 之后（样例未来月份），而业务动作使用服务端当前时刻。
     * 这里把用例涉及的告警与工单基准整体前移，保证时间顺序约束成立；事务结束回滚。
     */
    @org.junit.jupiter.api.BeforeEach
    void alignTimeline() {
        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        // 统一数据里告警 11-20 是 OPEN 却已有 ASSIGNED 工单；测试按"已派单"语义置为 PROCESSING
        jdbc.update("UPDATE device_alarm SET occurred_at = ?, response_deadline = ?, "
                + "status = 'PROCESSING', acknowledged_at = ?, recovery_check_started_at = NULL, "
                + "recovered_at = NULL, closed_at = NULL WHERE id BETWEEN 11 AND 20",
                now.minusHours(3), now.minusHours(2), now.minusHours(2));
        jdbc.update("UPDATE maintenance_work_order SET assigned_at = ?, accepted_at = NULL, "
                + "arrived_at = NULL, repaired_at = NULL, verified_at = NULL, closed_at = NULL, "
                + "status = 'ASSIGNED', repair_result = NULL, replaced_parts = NULL "
                + "WHERE id BETWEEN 11 AND 20", now.minusHours(1));
    }

    @Test
    void acceptMovesAssignedToAccepted() {
        MaintenanceWorkOrder order = workOrderService.accept(11L, 44L, "已接单");
        assertThat(order.getStatus()).isEqualTo("ACCEPTED");
        assertThat(order.getAcceptedAt()).isNotNull();
    }

    @Test
    void otherAccountCannotAccept() {
        assertThatThrownBy(() -> workOrderService.accept(11L, 50L, null))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("FORBIDDEN");
    }

    @Test
    void missingActorIsRejected() {
        assertThatThrownBy(() -> workOrderService.accept(11L, null, null))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("FORBIDDEN");
    }

    @Test
    void arriveBeforeAcceptIsRejected() {
        assertThatThrownBy(() -> workOrderService.arrive(11L, 44L, null))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("STATE_CONFLICT");
    }

    @Test
    void fullLifecycleThroughVerify() {
        Long id = 12L;
        assertThat(workOrderService.accept(id, 44L, null).getStatus()).isEqualTo("ACCEPTED");
        assertThat(workOrderService.arrive(id, 44L, null).getArrivedAt()).isNotNull();
        MaintenanceWorkOrder repaired = workOrderService.repair(id, 44L, "已更换风扇模块", "风扇 x1");
        assertThat(repaired.getStatus()).isEqualTo("REPAIRED");
        assertThat(repaired.getRepairResult()).isEqualTo("已更换风扇模块");

        MaintenanceWorkOrder verified = workOrderService.verify(id, 44L, "复核通过");
        assertThat(verified.getStatus()).isEqualTo("VERIFIED");

        DeviceAlarm alarm = alarmMapper.findById(verified.getAlarmId());
        assertThat(alarm.getRecoveryCheckStartedAt()).isNotNull();
    }

    @Test
    void repairRequiresResult() {
        workOrderService.accept(13L, 44L, null);
        workOrderService.arrive(13L, 44L, null);
        assertThatThrownBy(() -> workOrderService.repair(13L, 44L, "  ", null))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("VALIDATION_ERROR");
    }

    @Test
    void closeBeforeObservationWindowIsRejected() {
        Long id = 14L;
        workOrderService.accept(id, 44L, null);
        workOrderService.arrive(id, 44L, null);
        workOrderService.repair(id, 44L, "已修复", null);
        workOrderService.verify(id, 44L, null);
        // 刚复核完，5 分钟观察期未满
        assertThatThrownBy(() -> workOrderService.close(id, ACTOR, null))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("STATE_CONFLICT");
    }

    @Test
    void cancelKeepsAlarmUntouched() {
        DeviceAlarm before = alarmMapper.findById(11L);
        MaintenanceWorkOrder cancelled = workOrderService.cancel(15L, 44L, "运维调整");
        assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");
        assertThat(cancelled.getActiveAlarmId()).isNull();

        DeviceAlarm after = alarmMapper.findById(15L);
        assertThat(after.getStatus()).isEqualTo(before.getStatus());
    }

    @Test
    void cancelRequiresReason() {
        assertThatThrownBy(() -> workOrderService.cancel(16L, 44L, "  "))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("VALIDATION_ERROR");
    }

    @Test
    void assignRejectsAlarmThatAlreadyHasActiveOrder() {
        assertThatThrownBy(() -> workOrderService.assign(11L, 44L, 43L))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("ACTIVE_WORK_ORDER_EXISTS");
    }

    @Test
    void assignRejectsClosedAlarm() {
        assertThatThrownBy(() -> workOrderService.assign(1L, 44L, 43L))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("STATE_CONFLICT");
    }

    @Test
    void assignRequiresOpsOrAdminDispatcher() {
        // assign(alarmId, assigneeAccountId, actorAccountId)
        // 先取消现有工单，释放活动唯一键，让告警 19 可以再次派单
        workOrderService.cancel(19L, 44L, "释放用于派单测试");

        // 41 是 FINANCE_PLATFORM，没有 OPS/ADMIN，不能派单
        assertThatThrownBy(() -> workOrderService.assign(19L, 44L, 41L))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("FORBIDDEN");

        // 44 是 ADMIN 可以派单，43 是 OPS，可作为受派人
        MaintenanceWorkOrder created = workOrderService.assign(19L, 43L, 44L);
        assertThat(created.getStatus()).isEqualTo("ASSIGNED");
        assertThat(created.getAssigneeAccountId()).isEqualTo(43L);
    }

    @Test
    void assignRejectsNonOpsAssignee() {
        workOrderService.cancel(20L, 44L, "释放用于派单测试");
        // 41 是 FINANCE_PLATFORM，不能作为受派人
        assertThatThrownBy(() -> workOrderService.assign(20L, 41L, 43L))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("FORBIDDEN");
    }

    @Test
    void assignRejectsUnknownAssignee() {
        workOrderService.cancel(20L, 44L, "释放用于派单测试");
        assertThatThrownBy(() -> workOrderService.assign(20L, 9999L, 43L))
                .isInstanceOf(MonitoringException.class)
                .extracting("code").isEqualTo("VALIDATION_ERROR");
    }

    @Test
    void workOrderPageFiltersByStatus() {
        PageResult<MaintenanceWorkOrder> page = workOrderService.page(null, null, "ASSIGNED", null, 1, 50);
        assertThat(page.items()).isNotEmpty();
        assertThat(page.items()).allMatch(w -> "ASSIGNED".equals(w.getStatus()));
    }
    @Test
    void normalObservationClosesBothRecordsAndWritesOneEvent() {
        Long id = 17L;
        workOrderService.accept(id, 44L, "接单");
        workOrderService.arrive(id, 44L, "到场");
        workOrderService.repair(id, 44L, "修复探头", null);
        workOrderService.verify(id, 44L, "复核");
        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        jdbc.update("UPDATE device_alarm SET recovery_check_started_at=? WHERE id=?", now.minusMinutes(6), id);
        jdbc.update("UPDATE charging_pile SET last_heartbeat_at=? WHERE id=?", now, id);
        for (int minute = 6; minute >= 0; minute--) {
            jdbc.update("INSERT INTO monitor_reading(pile_id,gun_id,collected_at,power_kw) VALUES(?,?,?,1)",
                    id, id, now.minusMinutes(minute));
        }
        assertThat(workOrderService.close(id, ACTOR, "观察合格").getStatus()).isEqualTo("CLOSED");
        assertThat(alarmMapper.findById(id).getStatus()).isEqualTo("CLOSED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_order_event WHERE work_order_id=? AND event_type='CLOSED'", Long.class, id)).isEqualTo(1L);
    }

    @Test
    void verifiedOrderCanRestartObservationAfterAnotherFault() {
        Long id = 18L;
        workOrderService.accept(id, 44L, null);
        workOrderService.arrive(id, 44L, null);
        workOrderService.repair(id, 44L, "修复", null);
        workOrderService.verify(id, 44L, null);
        jdbc.update("UPDATE device_alarm SET recovery_check_started_at=NULL WHERE id=?", id);
        assertThat(workOrderService.verify(id, 44L, "再次修复复核").getStatus()).isEqualTo("VERIFIED");
        assertThat(alarmMapper.findById(id).getRecoveryCheckStartedAt()).isNotNull();
    }
}
