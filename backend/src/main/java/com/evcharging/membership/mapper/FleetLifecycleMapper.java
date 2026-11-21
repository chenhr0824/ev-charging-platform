package com.evcharging.membership.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface FleetLifecycleMapper {
    Account lockAccount(@Param("accountId") Long accountId);
    long fleetCount(@Param("accountId") Long accountId);
    List<FleetMapper.FleetRow> fleets(@Param("accountId") Long accountId, @Param("offset") long offset, @Param("limit") int limit);
    void insertFleet(@Param("row") Map<String, Object> row);
    int activeOrderCount(@Param("userId") Long userId);
    int setFleet(@Param("userId") Long userId, @Param("fleetId") Long fleetId);
    void insertHistory(@Param("userId") Long userId, @Param("fromFleet") Long fromFleet,
                       @Param("toFleet") Long toFleet, @Param("actor") Long actor);
    void insertInvitation(@Param("row") Map<String, Object> row);
    Invitation invitation(@Param("id") Long id, @Param("lock") boolean lock);
    List<Invitation> pending(@Param("userId") Long userId);
    int resolveInvitation(@Param("id") Long id, @Param("status") String status, @Param("at") LocalDateTime at);
    record Account(Long id, String accountType, String status) { }
    record Invitation(Long id, Long userId, Long fleetId, String fleetName, String status,
                      Long createdBy, LocalDateTime createdAt) { }
}
