package com.evcharging.membership.mapper;

import com.evcharging.membership.dto.FleetBill;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface FleetMapper {
    MemberRow lockMember(@Param("userId") Long userId);

    boolean activeLoginAccount(@Param("accountId") Long accountId, @Param("now") LocalDateTime now);

    boolean activeVehicleBinding(@Param("userId") Long userId, @Param("vehicleId") Long vehicleId);

    FleetRow fleet(@Param("fleetId") Long fleetId, @Param("lock") boolean lock);

    int setFleetLimit(@Param("fleetId") Long fleetId, @Param("limit") BigDecimal limit, @Param("at") LocalDateTime at);

    int setMemberLimit(@Param("userId") Long userId, @Param("limit") BigDecimal limit, @Param("at") LocalDateTime at);

    ProfileRow profile(@Param("userId") Long userId);

    long memberCount(@Param("fleetId") Long fleetId);

    List<ProfileRow> profiles(@Param("fleetId") Long fleetId, @Param("offset") long offset,
                              @Param("pageSize") int pageSize);

    QuotaUsage usage(@Param("userId") Long userId, @Param("fleetId") Long fleetId,
                     @Param("periodStart") LocalDate periodStart);

    List<MemberUsage> memberUsage(@Param("fleetId") Long fleetId, @Param("periodStart") LocalDate periodStart);

    FleetBill.Totals billTotals(@Param("fleetId") Long fleetId, @Param("periodStart") LocalDate periodStart);

    List<FleetBill.Order> billedOrders(@Param("fleetId") Long fleetId, @Param("periodStart") LocalDate periodStart,
                                      @Param("offset") long offset, @Param("pageSize") int pageSize);

    record MemberRow(Long id, Long accountId, Long fleetId, BigDecimal memberMonthlyLimit, String status) {
    }

    record FleetRow(Long id, Long accountId, String fleetName, String contactPhoneMask, BigDecimal creditLimit,
                    String status) {
    }

    record ProfileRow(Long id, Long accountId, String phoneMask, String realNameStatus, String memberLevel,
                      String registerChannel, LocalDateTime registeredAt, Long fleetId, BigDecimal memberMonthlyLimit,
                      String status) {
    }

    record QuotaUsage(BigDecimal usedAmount, BigDecimal reservedAmount) {
        public BigDecimal consumed() {
            return usedAmount.add(reservedAmount);
        }
    }

    record MemberUsage(Long userId, BigDecimal memberMonthlyLimit, BigDecimal usedAmount, BigDecimal reservedAmount) {
    }
}
