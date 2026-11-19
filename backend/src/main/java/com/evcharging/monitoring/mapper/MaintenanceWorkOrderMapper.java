package com.evcharging.monitoring.mapper;

import com.evcharging.monitoring.entity.MaintenanceWorkOrder;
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
                                        @Param("assigneeId") Long assigneeId,
                                        @Param("status") String status,
                                        @Param("offset") int offset,
                                        @Param("limit") int limit);

    long count(@Param("alarmId") Long alarmId,
               @Param("assigneeId") Long assigneeId,
               @Param("status") String status);

    /** 按状态流转更新工单，同时写入对应时间节点。 */
    int updateStatus(@Param("id") Long id,
                     @Param("status") String status,
                     @Param("acceptedAt") java.time.LocalDateTime acceptedAt,
                     @Param("arrivedAt") java.time.LocalDateTime arrivedAt,
                     @Param("repairedAt") java.time.LocalDateTime repairedAt,
                     @Param("verifiedAt") java.time.LocalDateTime verifiedAt,
                     @Param("closedAt") java.time.LocalDateTime closedAt,
                     @Param("repairResult") String repairResult,
                     @Param("replacedParts") String replacedParts);

    /** 校验账号是否持有指定角色（D 模块的表）。 */
    int countAccountRole(@Param("accountId") Long accountId, @Param("roleCode") String roleCode);

    /** 受派人账号存在且状态为 ACTIVE。 */
    int countActiveAccount(@Param("accountId") Long accountId);

    /** 判断某个角色码是否已在 sys_role 中配置；未配置时相关校验降级跳过。 */
    int existsRoleCode(@Param("roleCode") String roleCode);

    /** 判断 D 模块的角色表是否已就绪。 */
    int existsRoleTable();
}