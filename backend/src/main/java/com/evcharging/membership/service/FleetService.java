package com.evcharging.membership.service;

import com.evcharging.common.BusinessException;
import com.evcharging.common.PageResult;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.dto.FleetBill;
import com.evcharging.membership.dto.FleetUsage;
import com.evcharging.membership.dto.FleetView;
import com.evcharging.membership.dto.MemberProfile;
import com.evcharging.membership.dto.StartEligibility;
import com.evcharging.membership.mapper.FleetMapper;
import com.evcharging.membership.mapper.FleetMapper.FleetRow;
import com.evcharging.membership.mapper.FleetMapper.ProfileRow;
import com.evcharging.membership.service.facade.IdentityFacade;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
public class FleetService {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private final FleetMapper mapper;
    private final IdentityFacade identity;

    public FleetService(FleetMapper mapper, IdentityFacade identity) {
        this.mapper = mapper;
        this.identity = identity;
    }

    public FleetView get(CurrentActor actor, Long fleetId) {
        return view(scopedFleet(actor, fleetId, false));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<MemberProfile> members(CurrentActor actor, Long fleetId, int page, int pageSize, long offset) {
        scopedFleet(actor, fleetId, false);
        var count = mapper.memberCount(fleetId);
        var items = mapper.profiles(fleetId, offset, pageSize).stream().map(FleetService::profile).toList();
        return new PageResult<>(items, count, page, pageSize);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public FleetUsage usage(CurrentActor actor, Long fleetId, YearMonth period) {
        var fleet = scopedFleet(actor, fleetId, false);
        var month = period.atDay(1);
        var usage = mapper.usage(null, fleetId, month);
        var items = mapper.memberUsage(fleetId, month).stream().map(row -> new FleetUsage.MemberUsage(
                row.userId(), row.memberMonthlyLimit(), row.usedAmount(), row.reservedAmount(),
                remaining(row.memberMonthlyLimit(), row.usedAmount().add(row.reservedAmount())))).toList();
        return new FleetUsage(fleetId, period.toString(), fleet.creditLimit(), usage.usedAmount(), usage.reservedAmount(),
                remaining(fleet.creditLimit(), usage.consumed()), items);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public FleetBill bill(CurrentActor actor, Long fleetId, YearMonth period, int page, int pageSize, long offset) {
        scopedFleet(actor, fleetId, false);
        var month = period.atDay(1);
        var totals = mapper.billTotals(fleetId, month);
        var orders = mapper.billedOrders(fleetId, month, offset, pageSize);
        return new FleetBill(period.toString(), totals, new PageResult<>(orders, totals.orderCount(), page, pageSize));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FleetView setFleetLimit(CurrentActor actor, Long fleetId, BigDecimal limit) {
        var fleet = scopedFleet(actor, fleetId, true);
        if (limit == null || limit.signum() < 0) {
            throw BusinessException.invalid("creditLimit 必须是非负金额");
        }
        ensureLimit(limit, mapper.usage(null, fleetId, currentMonth()).consumed());
        mapper.setFleetLimit(fleetId, limit, nowUtc());
        return view(new FleetRow(fleet.id(), fleet.accountId(), fleet.fleetName(), fleet.contactPhoneMask(),
                limit, fleet.status()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MemberProfile setMemberLimit(CurrentActor actor, Long fleetId, Long userId, BigDecimal limit) {
        scopedFleet(actor, fleetId, false);
        var member = mapper.lockMember(userId);
        if (member == null || !fleetId.equals(member.fleetId())) {
            throw BusinessException.notFound("车队成员不存在");
        }
        if (limit != null && limit.signum() < 0) {
            throw BusinessException.invalid("memberMonthlyLimit 必须是非负金额或 null");
        }
        validateMemberLimit(actor, fleetId, userId, limit);
        mapper.setMemberLimit(userId, limit, nowUtc());
        return profile(mapper.profile(userId));
    }

    void validateMemberLimit(CurrentActor actor, Long fleetId, Long userId, BigDecimal limit) {
        var fleet = scopedFleet(actor, fleetId, true);
        if (!"ACTIVE".equals(fleet.status())) {
            throw BusinessException.conflict("STATE_CONFLICT", "车队已停用");
        }
        ensureLimit(limit, mapper.usage(userId, fleetId, currentMonth()).consumed());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForStop(Long userId, Long fleetId) {
        if (userId == null) {
            throw BusinessException.invalid("订单缺少会员信息");
        }
        if (mapper.lockMember(userId) == null) {
            throw BusinessException.notFound("会员不存在");
        }
        if (fleetId != null && mapper.fleet(fleetId, true) == null) {
            throw BusinessException.notFound("车队不存在");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public StartEligibility validateStart(CurrentActor actor, Long vehicleId, LocalDate periodStart) {        identity.requirePermission(actor, "orders:self", null);
        if (actor.memberUserId() == null) {
            throw new AccessDeniedException("Member identity required");
        }
        if (vehicleId == null || vehicleId <= 0 || periodStart == null || periodStart.getDayOfMonth() != 1) {
            throw BusinessException.invalid("vehicleId 或额度月份无效");
        }

        var member = mapper.lockMember(actor.memberUserId());
        if (member == null || !member.accountId().equals(actor.accountId())
                || !mapper.activeLoginAccount(actor.accountId(), nowUtc())) {
            throw new InsufficientAuthenticationException("Account unavailable");
        }
        if (!"ACTIVE".equals(member.status())) {
            throw BusinessException.conflict("STATE_CONFLICT", "会员当前不可开充");
        }
        if (!mapper.activeVehicleBinding(member.id(), vehicleId)) {
            throw BusinessException.conflict("VEHICLE_NOT_BOUND", "当前会员没有该车辆的有效绑定");
        }

        var fleet = member.fleetId() == null ? null : mapper.fleet(member.fleetId(), true);
        if (member.fleetId() != null && (fleet == null || !"ACTIVE".equals(fleet.status()))) {
            throw BusinessException.conflict("STATE_CONFLICT", "车队当前不可开充");
        }
        BigDecimal reserved = null;
        if (member.memberMonthlyLimit() != null) {
            reserved = remaining(member.memberMonthlyLimit(), mapper.usage(member.id(), member.fleetId(), periodStart).consumed());
        }
        if (fleet != null) {
            var fleetRemaining = remaining(fleet.creditLimit(), mapper.usage(null, fleet.id(), periodStart).consumed());
            reserved = reserved == null ? fleetRemaining : reserved.min(fleetRemaining);
        }
        if (reserved != null && reserved.signum() == 0) {
            throw BusinessException.conflict("QUOTA_EXCEEDED", "本月可用额度不足");
        }
        return new StartEligibility(member.id(), vehicleId, member.fleetId(), periodStart, reserved);
    }

    private FleetRow scopedFleet(CurrentActor actor, Long fleetId, boolean lock) {
        identity.requirePermission(actor, "fleet:manage", null);
        boolean platform = actor.roles().contains("ADMIN") && actor.allOperators();
        if (!platform && (!actor.roles().contains("FLEET") || !Objects.equals(fleetId, actor.fleetId())
                || actor.memberUserId() != null)) {
            throw new AccessDeniedException("Fleet scope denied");
        }
        var fleet = mapper.fleet(fleetId, lock);
        if (fleet == null || (!platform && !actor.accountId().equals(fleet.accountId()))) {
            throw BusinessException.notFound("车队不存在");
        }
        return fleet;
    }

    private static void ensureLimit(BigDecimal limit, BigDecimal consumed) {
        if (limit != null && limit.compareTo(consumed) < 0) {
            throw BusinessException.conflict("QUOTA_EXCEEDED", "额度不能低于当月已用与预占合计");
        }
    }

    private static BigDecimal remaining(BigDecimal limit, BigDecimal consumed) {
        return limit == null ? null : limit.subtract(consumed).max(ZERO);
    }

    private static LocalDate currentMonth() {
        return YearMonth.now(SHANGHAI).atDay(1);
    }

    private static LocalDateTime nowUtc() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    private static FleetView view(FleetRow fleet) {
        return new FleetView(fleet.id(), fleet.accountId(), fleet.fleetName(), fleet.contactPhoneMask(),
                fleet.creditLimit(), fleet.status());
    }

    private static MemberProfile profile(ProfileRow row) {
        return new MemberProfile(row.id(), row.accountId(), row.phoneMask(), row.realNameStatus(), row.memberLevel(),
                row.registerChannel(), row.registeredAt().toInstant(ZoneOffset.UTC), row.fleetId(),
                row.memberMonthlyLimit(), row.status());
    }
}
