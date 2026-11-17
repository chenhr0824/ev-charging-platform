package com.evcharging.monitoring.service;

import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.AlarmEvent;
import com.evcharging.monitoring.entity.DeviceAlarm;
import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
import com.evcharging.monitoring.entity.WorkOrderEvent;
import com.evcharging.monitoring.mapper.AlarmEventMapper;
import com.evcharging.monitoring.mapper.DeviceAlarmMapper;
import com.evcharging.monitoring.mapper.MaintenanceWorkOrderMapper;
import com.evcharging.monitoring.mapper.WorkOrderEventMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 派单与工单状态机。 */
@Service
public class WorkOrderService {
    /** 复核角色编码（取自 D 模块 sys_role 种子数据）。 */
    private static final String ROLE_OPS_ENGINEER = "OPS_ENGINEER";

    /** 工单状态机允许的下一步。 */
    private static final Set<String> ALLOWED = Set.of(
            "ASSIGNED", "ACCEPTED", "ARRIVED", "REPAIRED", "VERIFIED", "CLOSED", "CANCELLED");

    private final MaintenanceWorkOrderMapper workOrderMapper;
    private final DeviceAlarmMapper alarmMapper;
    private final WorkOrderEventMapper workOrderEventMapper;
    private final AlarmEventMapper alarmEventMapper;

    public WorkOrderService(MaintenanceWorkOrderMapper workOrderMapper,
                            DeviceAlarmMapper alarmMapper,
                            WorkOrderEventMapper workOrderEventMapper,
                            AlarmEventMapper alarmEventMapper) {
        this.workOrderMapper = workOrderMapper;
        this.alarmMapper = alarmMapper;
        this.workOrderEventMapper = workOrderEventMapper;
        this.alarmEventMapper = alarmEventMapper;
    }

    /**
     * 派单：校验告警状态、活动工单唯一性、受派人员角色，写工单与事件，
     * 并把告警推进到 PROCESSING。
     */
    @Transactional
    public MaintenanceWorkOrder assign(Long alarmId, Long assigneeAccountId,
                                       Long operatorAccountId, String workOrderNo, String note) {
        DeviceAlarm alarm = alarmMapper.findById(alarmId);
        if (alarm == null) {
            throw MonitoringException.notFound("告警不存在：" + alarmId);
        }
        if ("RECOVERED".equals(alarm.getStatus()) || "CLOSED".equals(alarm.getStatus())) {
            throw MonitoringException.conflict("ALARM_TERMINATED",
                    "已恢复或已关闭的告警不能派单，当前状态：" + alarm.getStatus());
        }
        if (workOrderMapper.findActiveByAlarmId(alarmId) != null) {
            throw MonitoringException.conflict("ACTIVE_WORK_ORDER_EXISTS",
                    "该告警已存在活动工单，不能重复派单");
        }
        verifyAssigneeRole(assigneeAccountId);

        LocalDateTime now = LocalDateTime.now();
        MaintenanceWorkOrder order = new MaintenanceWorkOrder();
        order.setWorkOrderNo(workOrderNo);
        order.setAlarmId(alarmId);
        order.setAssigneeAccountId(assigneeAccountId);
        order.setAssignedAt(now);
        order.setStatus("ASSIGNED");
        workOrderMapper.insert(order);

        workOrderEventMapper.insert(buildEvent(order.getId(), "CREATED", null, "ASSIGNED",
                operatorAccountId, note == null ? "创建工单并派单" : note));

        int moved = alarmMapper.markProcessing(alarmId, now);
        // 只有在仍是 OPEN（原本未响应）时才补记一次 ACKNOWLEDGED 事件，避免重复
        if (moved > 0 && "OPEN".equals(alarm.getStatus())) {
            alarmEventMapper.insert(buildAlarmEvent(alarmId, "ACKNOWLEDGED", operatorAccountId,
                    "派单后自动补记首次响应时间"));
        }
        return workOrderMapper.findById(order.getId());
    }

    /** 工单状态流转，按状态机校验并写对应时间节点。 */
    @Transactional
    public MaintenanceWorkOrder transit(Long workOrderId, String targetStatus,
                                        Long operatorAccountId, String repairResult,
                                        String replacedParts) {
        if (!ALLOWED.contains(targetStatus)) {
            throw MonitoringException.badRequest("INVALID_STATUS", "未知的工单状态：" + targetStatus);
        }
        MaintenanceWorkOrder order = workOrderMapper.findById(workOrderId);
        if (order == null) {
            throw MonitoringException.notFound("工单不存在：" + workOrderId);
        }
        String current = order.getStatus();
        if (current.equals(targetStatus)) {
            throw MonitoringException.conflict("STATUS_UNCHANGED", "工单已是目标状态：" + targetStatus);
        }
        if ("CLOSED".equals(current) || "CANCELLED".equals(current)) {
            throw MonitoringException.conflict("WORK_ORDER_TERMINATED",
                    "已闭环或已取消的工单不能继续流转，当前状态：" + current);
        }
        if (!isNextAllowed(current, targetStatus)) {
            throw MonitoringException.conflict("ILLEGAL_TRANSITION",
                    "不允许从 " + current + " 直接流转到 " + targetStatus);
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime accepted = null;
        LocalDateTime arrived = null;
        LocalDateTime repaired = null;
        LocalDateTime verified = null;
        LocalDateTime closed = null;
        switch (targetStatus) {
            case "ACCEPTED" -> accepted = now;
            case "ARRIVED" -> arrived = now;
            case "REPAIRED" -> repaired = now;
            case "VERIFIED" -> verified = now;
            case "CLOSED" -> closed = now;
            default -> { }
        }

        workOrderMapper.updateStatus(workOrderId, targetStatus, accepted, arrived,
                repaired, verified, closed, repairResult, replacedParts);
        workOrderEventMapper.insert(buildEvent(workOrderId, targetStatus, current, targetStatus,
                operatorAccountId, null));

        // 复核通过后开始恢复观察：只记录观察起点，状态仍是 PROCESSING。
        // 观察期满由定时任务置为 RECOVERED（RECOVERED 要求 recovered_at 非空，
        // 此刻还不能写 recovered_at，否则违反 chk_alarm_state_times）。
        if ("VERIFIED".equals(targetStatus)) {
            DeviceAlarm alarm = alarmMapper.findById(order.getAlarmId());
            if (alarm != null && "PROCESSING".equals(alarm.getStatus())) {
                alarmMapper.startRecoveryCheck(alarm.getId(), now);
                alarmEventMapper.insert(buildAlarmEvent(alarm.getId(), "RECOVERY_CHECK_STARTED",
                        operatorAccountId,
                        "工单复核通过，开始 " + alarm.getRecoveryCheckMinutes() + " 分钟恢复观察"));
            }
        }
        return workOrderMapper.findById(workOrderId);
    }

    public PageResult<MaintenanceWorkOrder> page(Long alarmId, Long assigneeId, String status,
                                                 int page, int pageSize) {
        int p = PageResult.normalizePage(page);
        int size = PageResult.normalizePageSize(pageSize);
        long total = workOrderMapper.count(alarmId, assigneeId, status);
        List<MaintenanceWorkOrder> items = workOrderMapper.findPage(alarmId, assigneeId, status,
                PageResult.offset(p, size), size);
        return PageResult.of(items, total, p, size);
    }

    public List<WorkOrderEvent> events(Long workOrderId) {
        return workOrderEventMapper.findByWorkOrderId(workOrderId);
    }

    /**
     * 校验受派人员持有 OPS_ENGINEER。D 模块的 sys_user_role / sys_role 尚未建表时跳过，
     * 便于独立测试库运行；表就绪后此校验立即生效。
     */
    private void verifyAssigneeRole(Long assigneeAccountId) {
        if (workOrderMapper.existsRoleTable() == 0) {
            return;
        }
        if (workOrderMapper.countAccountRole(assigneeAccountId, ROLE_OPS_ENGINEER) == 0) {
            throw MonitoringException.forbidden("ASSIGNEE_ROLE_REQUIRED",
                    "受派人员不具备 " + ROLE_OPS_ENGINEER + " 角色或角色已停用");
        }
    }

    private boolean isNextAllowed(String current, String target) {
        if ("CANCELLED".equals(target)) {
            return Set.of("ASSIGNED", "ACCEPTED", "ARRIVED", "REPAIRED").contains(current);
        }
        return switch (current) {
            case "ASSIGNED" -> "ACCEPTED".equals(target);
            case "ACCEPTED" -> "ARRIVED".equals(target);
            case "ARRIVED" -> "REPAIRED".equals(target);
            case "REPAIRED" -> "VERIFIED".equals(target);
            case "VERIFIED" -> "CLOSED".equals(target);
            default -> false;
        };
    }

    private WorkOrderEvent buildEvent(Long workOrderId, String type, String from, String to,
                                      Long actor, String content) {
        WorkOrderEvent event = new WorkOrderEvent();
        event.setWorkOrderId(workOrderId);
        event.setEventType(type);
        event.setFromStatus(from);
        event.setToStatus(to);
        event.setActorAccountId(actor);
        event.setEventAt(LocalDateTime.now());
        event.setContent(content);
        return event;
    }

    private AlarmEvent buildAlarmEvent(Long alarmId, String type, Long actor, String content) {
        AlarmEvent event = new AlarmEvent();
        event.setAlarmId(alarmId);
        event.setEventType(type);
        event.setActorAccountId(actor);
        event.setEventAt(LocalDateTime.now());
        event.setContent(content);
        return event;
    }
}