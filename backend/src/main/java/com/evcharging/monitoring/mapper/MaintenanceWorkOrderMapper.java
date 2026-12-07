package com.evcharging.monitoring.mapper;

import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MaintenanceWorkOrderMapper {
    int insert(MaintenanceWorkOrder order);

    MaintenanceWorkOrder findById(@Param("id") Long id);

    MaintenanceWorkOrder findActiveByAlarmId(@Param("alarmId") Long alarmId);

    List<MaintenanceWorkOrder> findByAlarmId(@Param("alarmId") Long alarmId);

    List<MaintenanceWorkOrder> findPage(@Param("alarmId") Long alarmId,
                                        @Param("assigneeAccountId") Long assigneeAccountId,
                                        @Param("status") String status,
                                          @Param("operatorIds") List<Long> operatorIds,
                                        @Param("offset") int offset,
                                        @Param("limit") int limit);

    long count(@Param("alarmId") Long alarmId,
               @Param("assigneeAccountId") Long assigneeAccountId,
                 @Param("status") String status,
                 @Param("operatorIds") List<Long> operatorIds);

    /**
     * 按状态流转更新工单，同时写对应时间节点。
     * expectedStatus 是前置状态，用于防止并发或重放越过状态机；
     * 返回 0 表示状态已被其它操作改变。
     */
    int updateStatus(@Param("id") Long id,
                     @Param("expectedStatus") String expectedStatus,
                     @Param("status") String status,
                     @Param("acceptedAt") LocalDateTime acceptedAt,
                     @Param("arrivedAt") LocalDateTime arrivedAt,
                     @Param("repairedAt") LocalDateTime repairedAt,
                     @Param("verifiedAt") LocalDateTime verifiedAt,
                     @Param("closedAt") LocalDateTime closedAt,
                     @Param("repairResult") String repairResult,
                     @Param("replacedParts") String replacedParts);

    /** 校验账号是否持有指定角色（D 模块的表）。 */
    int countAccountRole(@Param("accountId") Long accountId, @Param("roleCode") String roleCode);

    /** 受派人账号存在且状态为 ACTIVE。 */
    int countActiveAccount(@Param("accountId") Long accountId);

    int countActiveStaff(@Param("accountId") Long accountId);

    List<java.util.Map<String, Object>> findAssignees(@Param("roles") java.util.List<String> roles);

    List<java.util.Map<String, Object>> findActiveStaff();

    /** 判断某个角色码是否已在 sys_role 中配置；未配置时相关校验降级跳过。 */
    int existsRoleCode(@Param("roleCode") String roleCode);

    /** 判断 D 模块的角色表是否已就绪。 */
    int existsRoleTable();
}
