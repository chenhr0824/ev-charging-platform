package com.evcharging.billing.integration;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 仅用于 A/D Facade 尚未落地时的本地只读适配器和本地演示。
 * 正式联调后由 AssetPort / MemberPort 的提供方实现替换，不直接写 A/D 业务表。
 */
@Mapper
public interface BillingIntegrationMapper {
    IntegrationRows.GunRow selectGun(@Param("gunId") long gunId);

    IntegrationRows.MemberRow selectMemberByAccount(@Param("accountId") long accountId);

    IntegrationRows.VehicleBindingRow selectVehicleBinding(@Param("userId") long userId,
                                                            @Param("vehicleId") long vehicleId);

    IntegrationRows.FleetRow selectFleet(@Param("fleetId") long fleetId);

    BigDecimal selectMemberUsed(@Param("userId") long userId, @Param("periodStart") LocalDate periodStart);

    BigDecimal selectMemberReserved(@Param("userId") long userId, @Param("periodStart") LocalDate periodStart);

    BigDecimal selectFleetUsed(@Param("fleetId") long fleetId, @Param("periodStart") LocalDate periodStart);

    BigDecimal selectFleetReserved(@Param("fleetId") long fleetId, @Param("periodStart") LocalDate periodStart);

    IntegrationRows.CouponRow selectCoupon(@Param("issueId") long issueId);

    java.math.BigDecimal selectWalletBalance(@Param("userId") long userId);

    String selectWalletStatus(@Param("userId") long userId);

    Integer countStation(@Param("stationId") long stationId);

    Long selectStationOperator(@Param("stationId") long stationId);
}
