package com.evcharging.membership.service;

import com.evcharging.common.BusinessException;
import com.evcharging.membership.dto.PageResult;
import com.evcharging.membership.dto.*;
import com.evcharging.membership.mapper.FleetLifecycleMapper;
import com.evcharging.membership.mapper.FleetMapper;
import com.evcharging.membership.service.facade.IdentityFacade;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class FleetLifecycleService {
    private final FleetLifecycleMapper mapper;
    private final FleetMapper fleets;
    private final FleetService fleetService;
    private final ProfileVehicleService vehicles;
    private final OnboardingService onboarding;
    private final IdentityFacade identity;

    public FleetLifecycleService(FleetLifecycleMapper mapper, FleetMapper fleets, FleetService fleetService,
                                 ProfileVehicleService vehicles, OnboardingService onboarding, IdentityFacade identity) {
        this.mapper = mapper; this.fleets = fleets; this.fleetService = fleetService;
        this.vehicles = vehicles; this.onboarding = onboarding; this.identity = identity;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<FleetView> list(CurrentActor actor, int page, int size, long offset) {
        identity.requirePermission(actor, "fleet:manage", null);
        Long accountId = platform(actor) ? null : actor.accountId();
        if (!platform(actor) && !actor.roles().contains("FLEET")) throw new AccessDeniedException("Fleet scope denied");
        var items = mapper.fleets(accountId, offset, size).stream().map(FleetLifecycleService::view).toList();
        return new PageResult<>(items, mapper.fleetCount(accountId), page, size);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FleetView create(CurrentActor actor, Long accountId, String name, BigDecimal creditLimit) {
        identity.requirePermission(actor, "fleet:manage", null);
        Long owner = accountId == null ? actor.accountId() : accountId;
        if (!platform(actor) && (!actor.roles().contains("FLEET") || !Objects.equals(owner, actor.accountId())))
            throw new AccessDeniedException("Fleet scope denied");
        if (name == null || name.isBlank() || name.length() > 100 || creditLimit == null || creditLimit.signum() < 0
                || creditLimit.scale() > 2 || creditLimit.precision() > 12) throw BusinessException.invalid("车队信息无效");
        var account = mapper.lockAccount(owner);
        if (account == null || !"FLEET".equals(account.accountType()) || !"ACTIVE".equals(account.status()))
            throw BusinessException.conflict("STATE_CONFLICT", "车队账号不可用");
        if (mapper.fleetCount(owner) != 0) throw BusinessException.conflict("STATE_CONFLICT", "账号已拥有车队");
        Map<String, Object> row = new HashMap<>(); row.put("accountId", owner); row.put("name", name.trim()); row.put("creditLimit", creditLimit);
        try { mapper.insertFleet(row); } catch (DuplicateKeyException failure) { throw BusinessException.conflict("STATE_CONFLICT", "账号已拥有车队"); }
        return view(fleets.fleet(((Number) row.get("id")).longValue(), false));
    }

    public record Card(String username, String password) { }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<String> openCards(CurrentActor actor, Long fleetId, List<Card> cards) {
        if (cards == null || cards.isEmpty() || cards.size() > 100) throw BusinessException.invalid("开卡数量须为 1–100");
        var fleet = fleetService.scopedFleet(actor, fleetId, true);
        if (!"ACTIVE".equals(fleet.status())) throw BusinessException.conflict("STATE_CONFLICT", "车队不可用");
        Set<String> names = new HashSet<>();
        for (var card : cards) {
            if (card == null || card.username() == null || !names.add(card.username().toLowerCase(Locale.ROOT)))
                throw BusinessException.invalid("账号不能为空且不能重复");
        }
        List<String> ids = new ArrayList<>();
        for (var card : cards) {
            Long id = onboarding.createAccount(card.username(), card.password(), fleetId, "ADMIN");
            mapper.insertHistory(id, null, fleetId, actor.accountId()); ids.add(id.toString());
        }
        return ids;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FleetInvitation invite(CurrentActor actor, Long fleetId, Long userId) {
        identity.requirePermission(actor, "fleet:manage", null);
        var member = lockMember(userId);
        var fleet = fleetService.scopedFleet(actor, fleetId, true);
        if (!"ACTIVE".equals(fleet.status()) || !"ACTIVE".equals(member.status())) throw BusinessException.conflict("STATE_CONFLICT", "会员或车队不可用");
        if (Objects.equals(member.fleetId(), fleetId)) throw BusinessException.conflict("STATE_CONFLICT", "会员已在该车队");
        Map<String, Object> row = new HashMap<>(); row.put("userId", userId); row.put("fleetId", fleetId); row.put("actor", actor.accountId());
        try { mapper.insertInvitation(row); } catch (DuplicateKeyException failure) { throw BusinessException.conflict("STATE_CONFLICT", "该会员已有待处理邀请"); }
        return invitation(mapper.invitation(((Number) row.get("id")).longValue(), false));
    }

    public List<FleetInvitation> invitations(CurrentActor actor) {
        identity.requirePermission(actor, "membership:self", null);
        if (actor.memberUserId() == null) throw new AccessDeniedException("Member required");
        return mapper.pending(actor.memberUserId()).stream().map(FleetLifecycleService::invitation).toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FleetInvitation respond(CurrentActor actor, Long id, String decision) {
        identity.requirePermission(actor, "membership:self", null);
        if (actor.memberUserId() == null || !List.of("ACCEPTED", "DECLINED").contains(decision)) throw BusinessException.invalid("邀请操作无效");
        var found = mapper.invitation(id, false);
        if (found == null || !Objects.equals(found.userId(), actor.memberUserId())) throw BusinessException.notFound("邀请不存在");
        var member = lockMember(actor.memberUserId());
        if (!Objects.equals(member.accountId(), actor.accountId()) || !"ACTIVE".equals(member.status())) throw new AccessDeniedException("Member unavailable");
        if ("ACCEPTED".equals(decision)) lockFleets(member.fleetId(), found.fleetId());
        var invite = mapper.invitation(id, true);
        if (!"PENDING".equals(invite.status())) {
            if (decision.equals(invite.status())) return invitation(invite);
            throw BusinessException.conflict("STATE_CONFLICT", "邀请已处理");
        }
        if ("ACCEPTED".equals(decision)) moveLocked(actor, member, found.fleetId());
        mapper.resolveInvitation(id, decision, now());
        return invitation(mapper.invitation(id, false));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void remove(CurrentActor actor, Long fleetId, Long userId) {
        identity.requirePermission(actor, "fleet:manage", null);
        var member = lockMember(userId);
        if (!Objects.equals(member.fleetId(), fleetId)) throw BusinessException.notFound("车队成员不存在");
        fleetService.scopedFleet(actor, fleetId, true);
        moveLocked(actor, member, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void transfer(CurrentActor actor, Long fleetId, Long userId, Long targetFleetId) {
        identity.requirePermission(actor, "fleet:manage", null);
        if (!platform(actor)) throw new AccessDeniedException("Transfer requires platform scope");
        var member = lockMember(userId);
        if (!Objects.equals(member.fleetId(), fleetId)) throw BusinessException.notFound("车队成员不存在");
        if (targetFleetId == null || targetFleetId <= 0 || Objects.equals(fleetId, targetFleetId)) throw BusinessException.invalid("目标车队无效");
        lockFleets(fleetId, targetFleetId);
        moveLocked(actor, member, targetFleetId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VehicleView bindVehicle(CurrentActor actor, Long fleetId, Long userId, String plate, String model,
                                   BigDecimal capacity, BigDecimal power, boolean fast) {
        var member = managedMember(actor, fleetId, userId);
        return vehicles.bindForMember(member.id(), plate, model, capacity, power, fast);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VehicleUnboundView unbindVehicle(CurrentActor actor, Long fleetId, Long userId, Long bindingId) {
        var member = managedMember(actor, fleetId, userId);
        return vehicles.unbindForMember(member.id(), bindingId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VehicleView transferVehicle(CurrentActor actor, Long fleetId, Long sourceId, Long targetId, Long bindingId) {
        identity.requirePermission(actor, "fleet:manage", null);
        if (sourceId == null || targetId == null || sourceId <= 0 || targetId <= 0 || sourceId.equals(targetId))
            throw BusinessException.invalid("用车人无效");
        var ids = new TreeSet<>(List.of(sourceId, targetId));
        for (Long id : ids) {
            var member = lockMember(id);
            if (!Objects.equals(member.fleetId(), fleetId) || !"ACTIVE".equals(member.status()))
                throw BusinessException.notFound("车队成员不存在或不可用");
        }
        var fleet = fleetService.scopedFleet(actor, fleetId, true);
        if (!"ACTIVE".equals(fleet.status())) throw BusinessException.conflict("STATE_CONFLICT", "车队不可用");
        return vehicles.transferForMembers(sourceId, targetId, bindingId);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<VehicleView> driverVehicles(CurrentActor actor, Long fleetId, Long userId, int page, int size, long offset) {
        fleetService.scopedFleet(actor, fleetId, false);
        var member = fleets.profile(userId);
        if (member == null || !Objects.equals(member.fleetId(), fleetId)) throw BusinessException.notFound("车队成员不存在");
        return vehicles.vehiclesForMember(userId, member.accountId(), page, size, offset);
    }

    private FleetMapper.MemberRow managedMember(CurrentActor actor, Long fleetId, Long userId) {
        identity.requirePermission(actor, "fleet:manage", null);
        var member = lockMember(userId);
        if (!Objects.equals(member.fleetId(), fleetId)) throw BusinessException.notFound("车队成员不存在");
        var fleet = fleetService.scopedFleet(actor, fleetId, true);
        if (!"ACTIVE".equals(member.status()) || !"ACTIVE".equals(fleet.status())) throw BusinessException.conflict("STATE_CONFLICT", "会员或车队不可用");
        return member;
    }

    private FleetMapper.MemberRow lockMember(Long id) {
        if (id == null || id <= 0) throw BusinessException.invalid("会员 ID 无效");
        var member = fleets.lockMember(id);
        if (member == null) throw BusinessException.notFound("会员不存在");
        return member;
    }

    private void lockFleets(Long from, Long to) {
        var ids = new TreeSet<Long>(); if (from != null) ids.add(from); if (to != null) ids.add(to);
        for (Long id : ids) if (fleets.fleet(id, true) == null) throw BusinessException.notFound("车队不存在");
    }

    private void moveLocked(CurrentActor actor, FleetMapper.MemberRow member, Long target) {
        if (Objects.equals(member.fleetId(), target)) throw BusinessException.conflict("STATE_CONFLICT", "会员已在目标车队");
        if (mapper.activeOrderCount(member.id()) > 0) throw BusinessException.conflict("STATE_CONFLICT", "存在活动订单，不能变更车队");
        var period = YearMonth.now(ZoneId.of("Asia/Shanghai")).atDay(1);
        var memberUsage = fleets.usage(member.id(), null, period).consumed();
        if (member.memberMonthlyLimit() != null && member.memberMonthlyLimit().compareTo(memberUsage) < 0)
            throw BusinessException.conflict("QUOTA_EXCEEDED", "会员当前月额度不足");
        if (target != null) {
            var fleet = fleets.fleet(target, false);
            if (fleet == null || !"ACTIVE".equals(fleet.status())) throw BusinessException.conflict("STATE_CONFLICT", "目标车队不可用");
            if (fleet.creditLimit().compareTo(fleets.usage(null, target, period).consumed()) < 0)
                throw BusinessException.conflict("QUOTA_EXCEEDED", "目标车队额度不足");
        }
        mapper.setFleet(member.id(), target);
        mapper.insertHistory(member.id(), member.fleetId(), target, actor.accountId());
    }

    private static boolean platform(CurrentActor actor) { return actor.roles().contains("ADMIN") && actor.allOperators(); }
    private static LocalDateTime now() { return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS); }
    private static FleetView view(FleetMapper.FleetRow f) { return new FleetView(f.id(), f.accountId(), f.fleetName(), f.contactPhoneMask(), f.creditLimit(), f.status()); }
    private static FleetInvitation invitation(FleetLifecycleMapper.Invitation i) {
        return new FleetInvitation(i.id(), i.userId(), i.fleetId(), i.fleetName(), i.status(), i.createdBy(), i.createdAt().toInstant(ZoneOffset.UTC));
    }
}
