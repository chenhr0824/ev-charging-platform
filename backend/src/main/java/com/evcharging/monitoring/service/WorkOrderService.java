package com.evcharging.monitoring.service;

import com.evcharging.common.TimeSupport;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
import com.evcharging.monitoring.entity.WorkOrderEvent;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.mapper.MaintenanceWorkOrderMapper;
import com.evcharging.monitoring.mapper.WorkOrderEventMapper;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 派单与维修动作。按《业务接口规范》5 节拆成 accept/arrive/repair/verify/close/cancel，
 * 每个动作只允许受派人或 ADMIN 执行。
 */
@Service
public class WorkOrderService {
    /**
     * 组内目前并存两套角色码：
     * main 的 database/seed/membership.sql 用 OPS_ENGINEER / PLATFORM_ADMIN，
     * D 的 feature/d-auth-rbac 分支用规范 2.2 的 OPS / ADMIN。
     * 两套都认，待组里统一后收敛成一套。
     */
    private static final java.util.List<String> DISPATCH_ROLES = java.util.List.of("OPS", "OPS_ENGINEER");
    private static final java.util.List<String> ASSIGNEE_ROLES = java.util.List.of(
            "OPS", "OPS_ENGINEER", "OPS_SUPERVISOR");
    private static final java.util.List<String> ADMIN_ROLES = java.util.List.of("ADMIN", "PLATFORM_ADMIN");

    private final MaintenanceWorkOrderMapper workOrderMapper;
    private final DeviceAlarmMapper alarmMapper;
    private final WorkOrderEventMapper workOrderEventMapper;
    private final AlarmService alarmService;
    private final com.evcharging.assets.service.facade.AssetFacade assetFacade;

    public WorkOrderService(MaintenanceWorkOrderMapper workOrderMapper,
                            DeviceAlarmMapper alarmMapper,
                            WorkOrderEventMapper workOrderEventMapper,
                            AlarmService alarmService,
                            com.evcharging.assets.service.facade.AssetFacade assetFacade) {
        this.workOrderMapper = workOrderMapper;
        this.alarmMapper = alarmMapper;
        this.workOrderEventMapper = workOrderEventMapper;
        this.alarmService = alarmService;
        this.assetFacade = assetFacade;
    }

    /** 派单：告警可从 OPEN/ACKNOWLEDGED 进入 PROCESSING，同一告警只允许一张活动工单。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MaintenanceWorkOrder assign(Long alarmId, Long assigneeAccountId, Long actorAccountId) {
        DeviceAlarm alarm = alarmMapper.findById(alarmId);
        if (alarm == null) {
            throw MonitoringException.notFound("告警不存在：" + alarmId);
        }
        if ("RECOVERED".equals(alarm.getStatus()) || "CLOSED".equals(alarm.getStatus())) {
            throw MonitoringException.stateConflict("已恢复或已关闭的告警不能派单，当前状态：" + alarm.getStatus());
        }
        if (workOrderMapper.findActiveByAlarmId(alarmId) != null) {
            throw MonitoringException.stateConflict("ACTIVE_WORK_ORDER_EXISTS", "该告警已存在活动工单");
        }
        verifyDispatcher(actorAccountId);
        verifyAssigneeExists(assigneeAccountId);

        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        MaintenanceWorkOrder order = new MaintenanceWorkOrder();
        order.setWorkOrderNo(nextWorkOrderNo(now));
        order.setAlarmId(alarmId);
        order.setAssigneeAccountId(assigneeAccountId);
        order.setAssignedAt(now);
        order.setStatus("ASSIGNED");
        try {
            workOrderMapper.insert(order);
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            // 并发下两个请求同时派单，uk_work_order_active 兜底
            throw MonitoringException.stateConflict("ACTIVE_WORK_ORDER_EXISTS", "该告警已存在活动工单");
        }

        writeWorkOrderEvent(order.getId(), "CREATED", null, "ASSIGNED", actorAccountId,
                "创建工单并派单给账号 " + assigneeAccountId);

        boolean wasOpen = "OPEN".equals(alarm.getStatus());
        if (alarmMapper.markProcessing(alarmId, now) > 0 && wasOpen) {
            alarmService.writeEvent(alarmId, "ACKNOWLEDGED", actorAccountId,
                    "派单后自动补记首次响应时间");
        }
        return workOrderMapper.findById(order.getId());
    }

    public MaintenanceWorkOrder detail(Long workOrderId) {
        MaintenanceWorkOrder order = workOrderMapper.findById(workOrderId);
        if (order == null) {
            throw MonitoringException.notFound("工单不存在：" + workOrderId);
        }
        return order;
    }

    public PageResult<MaintenanceWorkOrder> page(Long alarmId, Long assigneeAccountId, String status,
                                                 List<Long> operatorIds, int page, int pageSize) {
        int p = PageResult.normalizePage(page);
        int size = PageResult.normalizePageSize(pageSize);
        long total = workOrderMapper.count(alarmId, assigneeAccountId, status, operatorIds);
        return PageResult.of(workOrderMapper.findPage(alarmId, assigneeAccountId, status, operatorIds,
                PageResult.offset(p, size), size), total, p, size);
    }

    /** 派单下拉可选账号：优先返回已配置的运维角色账号，旧库未装角色表时回落到后台员工账号。 */
    public List<java.util.Map<String, Object>> assignees() {
        return anyRoleConfigured(ASSIGNEE_ROLES)
                ? workOrderMapper.findAssignees(ASSIGNEE_ROLES)
                : workOrderMapper.findActiveStaff();
    }

    public PageResult<WorkOrderEvent> events(Long workOrderId, int page, int pageSize) {
        detail(workOrderId);
        int p = PageResult.normalizePage(page);
        int size = PageResult.normalizePageSize(pageSize);
        long total = workOrderEventMapper.countByWorkOrderId(workOrderId);
        return PageResult.of(workOrderEventMapper.findPage(workOrderId, PageResult.offset(p, size), size),
                total, p, size);
    }

    /** 接单：ASSIGNED → ACCEPTED，仅受派人或 ADMIN。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MaintenanceWorkOrder accept(Long workOrderId, Long actorAccountId, String comment) {
        return transit(workOrderId, actorAccountId, "ASSIGNED", "ACCEPTED", comment, null, null);
    }

    /** 到场：ACCEPTED → ARRIVED。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MaintenanceWorkOrder arrive(Long workOrderId, Long actorAccountId, String comment) {
        return transit(workOrderId, actorAccountId, "ACCEPTED", "ARRIVED", comment, null, null);
    }

    /** 修复完成：ARRIVED → REPAIRED，记录结果与更换件。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MaintenanceWorkOrder repair(Long workOrderId, Long actorAccountId,
                                       String repairResult, String replacedParts) {
        if (repairResult == null || repairResult.isBlank()) {
            throw MonitoringException.invalid("repairResult 不能为空");
        }
        return transit(workOrderId, actorAccountId, "ARRIVED", "REPAIRED", null, repairResult, replacedParts);
    }

    /** 复核通过：REPAIRED → VERIFIED，同时给告警记录恢复观察起点。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MaintenanceWorkOrder verify(Long workOrderId, Long actorAccountId, String comment) {
        MaintenanceWorkOrder order = transit(workOrderId, actorAccountId, "REPAIRED", "VERIFIED",
                comment, null, null);
        DeviceAlarm alarm = alarmMapper.findById(order.getAlarmId());
        if (alarm != null && "PROCESSING".equals(alarm.getStatus())) {
            alarmMapper.startRecoveryCheck(alarm.getId(), TimeSupport.toDatabase(Instant.now()));
            alarmService.writeEvent(alarm.getId(), "RECOVERY_CHECK_STARTED", actorAccountId,
                    "工单复核通过，开始 " + alarm.getRecoveryCheckMinutes() + " 分钟恢复观察");
        }
        return order;
    }

    /**
     * 关闭：VERIFIED → CLOSED。规范要求观察合格才关工单与告警，
     * 因此这里校验告警已进入观察期并已满 recoveryCheckMinutes。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MaintenanceWorkOrder close(Long workOrderId, com.evcharging.membership.dto.CurrentActor actor,
                                      String comment) {
        Long actorAccountId = actor.accountId();
        MaintenanceWorkOrder order = detail(workOrderId);
        assertActor(order, actorAccountId);
        if (!"VERIFIED".equals(order.getStatus())) {
            throw MonitoringException.stateConflict(
                    "只有 VERIFIED 的工单可以关闭，当前状态：" + order.getStatus());
        }
        DeviceAlarm alarm = alarmMapper.findById(order.getAlarmId());
        if (alarm != null) {
            if (alarm.getRecoveryCheckStartedAt() == null) {
                throw MonitoringException.stateConflict("告警尚未开始恢复观察，不能关闭");
            }
            long elapsed = Duration.between(alarm.getRecoveryCheckStartedAt(), TimeSupport.toDatabase(Instant.now())).toMinutes();
            int required = alarm.getRecoveryCheckMinutes() == null ? 0 : alarm.getRecoveryCheckMinutes();
            if (elapsed < required) {
                throw MonitoringException.stateConflict(
                        "恢复观察未满 " + required + " 分钟（已观察 " + elapsed + " 分钟）");
            }
        }

        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        if (workOrderMapper.updateStatus(workOrderId, "VERIFIED", "CLOSED",
                null, null, null, null, now, null, null) == 0) {
            throw MonitoringException.stateConflict("工单关闭失败，状态已变化");
        }
        writeWorkOrderEvent(workOrderId, "CLOSED", "VERIFIED", "CLOSED", actorAccountId, comment);

        if (alarm != null) {
            if (!"RECOVERED".equals(alarm.getStatus())
                    && alarmMapper.markRecovered(alarm.getId(), alarm.getRecoveryCheckStartedAt(), now) == 0) {
                throw MonitoringException.stateConflict(
                        "告警无法置为已恢复，当前状态：" + alarm.getStatus());
            }
            if (alarmMapper.close(alarm.getId(), now) == 0) {
                throw MonitoringException.stateConflict(
                        "告警关闭失败，状态未处于 RECOVERED：" + alarm.getStatus());
            }
            alarmService.writeEvent(alarm.getId(), "CLOSED", actorAccountId,
                    comment == null || comment.isBlank() ? "维修复核完成，告警关闭" : comment);
            // 规范 5 节：关闭后经 A 重算可用性；仍有活动订单则由 A 恢复 OCCUPIED
            refreshDevice(alarm, actor, "MONITORING-CLOSE-" + alarm.getId());
        }
        return workOrderMapper.findById(workOrderId);
    }

    /** 取消：未关闭工单可取消，不动告警。事件类型用 REMARK，记录 toStatus=CANCELLED。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MaintenanceWorkOrder cancel(Long workOrderId, Long actorAccountId, String reason) {
        MaintenanceWorkOrder order = detail(workOrderId);
        assertActor(order, actorAccountId);
        if ("CLOSED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw MonitoringException.stateConflict("已关闭或已取消的工单不能取消");
        }
        if (reason == null || reason.isBlank()) {
            throw MonitoringException.invalid("取消必须填写 reason");
        }
        if (workOrderMapper.updateStatus(workOrderId, order.getStatus(), "CANCELLED",
                null, null, null, null, null, null, null) == 0) {
            throw MonitoringException.stateConflict("工单取消失败，状态已变化");
        }
        writeWorkOrderEvent(workOrderId, "REMARK", order.getStatus(), "CANCELLED", actorAccountId, reason);
        return workOrderMapper.findById(workOrderId);
    }

    private MaintenanceWorkOrder transit(Long workOrderId, Long actorAccountId,
                                         String expectStatus, String targetStatus,
                                         String comment, String repairResult, String replacedParts) {
        MaintenanceWorkOrder order = detail(workOrderId);
        assertActor(order, actorAccountId);
        if (!expectStatus.equals(order.getStatus())) {
            throw MonitoringException.stateConflict(
                    "只允许从 " + expectStatus + " 流转到 " + targetStatus + "，当前状态：" + order.getStatus());
        }
        LocalDateTime now = TimeSupport.toDatabase(Instant.now());
        LocalDateTime accepted = "ACCEPTED".equals(targetStatus) ? now : null;
        LocalDateTime arrived = "ARRIVED".equals(targetStatus) ? now : null;
        LocalDateTime repaired = "REPAIRED".equals(targetStatus) ? now : null;
        LocalDateTime verified = "VERIFIED".equals(targetStatus) ? now : null;
        if (workOrderMapper.updateStatus(workOrderId, expectStatus, targetStatus, accepted, arrived,
                repaired, verified, null, repairResult, replacedParts) == 0) {
            throw MonitoringException.stateConflict(
                    "工单状态已被其它操作改变，当前期望：" + expectStatus);
        }
        writeWorkOrderEvent(workOrderId, targetStatus, expectStatus, targetStatus, actorAccountId, comment);
        return workOrderMapper.findById(workOrderId);
    }

    /** 调 A 重算设备可用性。桩级告警用 refreshPile，枪级用 refreshAvailability。 */
    private void refreshDevice(DeviceAlarm alarm, com.evcharging.membership.dto.CurrentActor actor,
                               String sourceEventId) {
        com.evcharging.assets.security.AssetActor assetActor =
                new com.evcharging.assets.security.AssetActor(
                        actor.accountId(),
                        new java.util.HashSet<>(actor.roles()),
                        new java.util.HashSet<>(actor.permissions()),
                        actor.allOperators(),
                        new java.util.HashSet<>(actor.operatorIds()));
        if (alarm.getGunId() != null) {
            assetFacade.refreshAvailability(alarm.getGunId(), "MONITORING", sourceEventId, assetActor);
        } else {
            assetFacade.refreshPile(alarm.getPileId(), "MONITORING", sourceEventId, assetActor);
        }
    }

    private void assertActor(MaintenanceWorkOrder order, Long actorAccountId) {
        if (actorAccountId == null) {
            throw MonitoringException.forbidden("缺少操作人身份");
        }
        if (actorAccountId.equals(order.getAssigneeAccountId())) {
            return;
        }
        // 管理员放行；未配置管理员角色时不额外放行，避免绕过受派人限制
        if (hasAnyRole(actorAccountId, ADMIN_ROLES)) {
            return;
        }
        throw MonitoringException.forbidden("只有受派人或管理员可以执行该维修动作");
    }

    /** 角色码是否已在 sys_role 中配置；未配置说明 D 尚未落地该角色，校验降级跳过。 */
    private boolean roleConfigured(String roleCode) {
        return workOrderMapper.existsRoleCode(roleCode) > 0;
    }

    /** 规范 5 节：OPS 可派单；ADMIN 亦可。角色未配置时降级跳过。 */
    private void verifyDispatcher(Long actorAccountId) {
        if (actorAccountId == null) {
            throw MonitoringException.forbidden("缺少操作人身份");
        }
        if (!anyRoleConfigured(DISPATCH_ROLES) && !anyRoleConfigured(ADMIN_ROLES)) {
            return;
        }
        if (!hasAnyRole(actorAccountId, DISPATCH_ROLES) && !hasAnyRole(actorAccountId, ADMIN_ROLES)) {
            throw MonitoringException.forbidden("派单需要 OPS 或 ADMIN 角色");
        }
    }

    private boolean hasAnyRole(Long accountId, java.util.List<String> roleCodes) {
        for (String code : roleCodes) {
            if (roleConfigured(code) && workOrderMapper.countAccountRole(accountId, code) > 0) {
                return true;
            }
        }
        return false;
    }

    private boolean anyRoleConfigured(java.util.List<String> roleCodes) {
        for (String code : roleCodes) {
            if (roleConfigured(code)) {
                return true;
            }
        }
        return false;
    }

    /** 受派人必须是启用账号，且具备运维/维修角色；旧库未装角色表时要求是后台员工。 */
    private void verifyAssigneeExists(Long assigneeAccountId) {
        if (assigneeAccountId == null) {
            throw MonitoringException.invalid("assigneeAccountId 不能为空");
        }
        if (workOrderMapper.countActiveAccount(assigneeAccountId) == 0) {
            throw MonitoringException.invalid("受派人账号不存在或已停用：" + assigneeAccountId);
        }
        if (!anyRoleConfigured(ASSIGNEE_ROLES)) {
            if (workOrderMapper.countActiveStaff(assigneeAccountId) == 0) {
                throw MonitoringException.forbidden("受派人必须是启用中的后台员工账号");
            }
            return;
        }
        if (!hasAnyRole(assigneeAccountId, ASSIGNEE_ROLES)) {
            throw MonitoringException.forbidden("受派人必须拥有 OPS、OPS_ENGINEER 或 OPS_SUPERVISOR 角色");
        }
    }

    private String nextWorkOrderNo(LocalDateTime now) {
        // 毫秒级时间戳 + 2 位随机，避免秒级 + 3 位随机在高并发下撞唯一键
        return "WO" + now.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"))
                + String.format("%02d", (int) (Math.random() * 100));
    }

    private void writeWorkOrderEvent(Long workOrderId, String type, String from, String to,
                                     Long actor, String content) {
        WorkOrderEvent event = new WorkOrderEvent();
        event.setWorkOrderId(workOrderId);
        event.setEventType(type);
        event.setFromStatus(from);
        event.setToStatus(to);
        event.setActorAccountId(actor);
        event.setEventAt(TimeSupport.toDatabase(Instant.now()));
        event.setContent(content);
        workOrderEventMapper.insert(event);
    }
}
