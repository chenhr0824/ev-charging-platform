package com.evcharging.membership.service;

import com.evcharging.common.BusinessException;
import com.evcharging.common.PageResult;
import com.evcharging.common.SensitiveFields;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.dto.MemberProfile;
import com.evcharging.membership.dto.VehicleUnboundView;
import com.evcharging.membership.dto.VehicleView;
import com.evcharging.membership.mapper.ProfileVehicleMapper;
import com.evcharging.membership.mapper.ProfileVehicleMapper.BoundVehicleRow;
import com.evcharging.membership.mapper.ProfileVehicleMapper.ProfileRow;
import com.evcharging.membership.mapper.ProfileVehicleMapper.VehicleRow;
import com.evcharging.membership.service.facade.IdentityFacade;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;

@Service
public class ProfileVehicleService {
    private final ProfileVehicleMapper mapper;
    private final IdentityFacade identity;
    private final SensitiveFields sensitive;

    public ProfileVehicleService(ProfileVehicleMapper mapper, IdentityFacade identity, SensitiveFields sensitive) {
        this.mapper = mapper;
        this.identity = identity;
        this.sensitive = sensitive;
    }

    public MemberProfile profile(CurrentActor actor) {
        requireOwner(actor);
        return profile(requireProfile(actor));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MemberProfile updateProfile(CurrentActor actor, boolean hasPhone, String phone) {
        lockOwner(actor);
        if (hasPhone) {
            writeAccountPhone(actor.accountId(), phone);
        }
        return profile(requireProfile(actor));
    }

    void writeAccountPhone(Long accountId, String phone) {
        String normalized = phone == null ? null : normalizePhone(phone);
        String hash = normalized == null ? null : sensitive.hmac(normalized);
        String legacyHash = legacyMainlandPhoneHash(normalized);
        if (legacyHash != null && mapper.phoneInUse(legacyHash, accountId)) {
            throw BusinessException.conflict("STATE_CONFLICT", "该手机号已被使用");
        }
        byte[] cipher = normalized == null ? null : sensitive.encrypt(normalized);
        String mask = normalized == null ? null : phoneMask(normalized);
        try {
            mapper.updatePhone(accountId, cipher, mask, hash);
        } catch (DuplicateKeyException failure) {
            throw BusinessException.conflict("STATE_CONFLICT", "该手机号已被使用");
        }
    }

    static String normalizePhone(String phone) {
        String normalized = phone == null ? null : phone.strip();
        if (normalized == null || !normalized.matches("\\+?[0-9]{7,15}")) {
            throw BusinessException.invalid("请输入 7–15 位数字的电话号码，可带国际区号前缀 +");
        }
        if (normalized.matches("\\+?0+")) {
            throw BusinessException.invalid("请输入有效的电话号码");
        }
        if (normalized.matches("\\+861[0-9]{10}")) {
            normalized = normalized.substring(3);
        }
        if (normalized.matches("1[0-9]{10}") && !normalized.matches("1[3-9][0-9]{9}")) {
            throw BusinessException.invalid("请输入有效的电话号码");
        }
        return normalized;
    }

    String legacyMainlandPhoneHash(String normalized) {
        return normalized != null && normalized.matches("1[0-9]{10}") ? sensitive.hmac("+86" + normalized) : null;
    }

    static String phoneMask(String phone) {
        boolean shortNumber = phone.length() < 9;
        return phone.substring(0, shortNumber ? 1 : 3) + "****"
                + phone.substring(phone.length() - (shortNumber ? 2 : 4));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<VehicleView> vehicles(CurrentActor actor, int page, int pageSize, long offset) {
        requireOwner(actor);
        requireProfile(actor);
        var count = mapper.countVehicles(actor.memberUserId(), actor.accountId());
        var rows = mapper.findVehicles(actor.memberUserId(), actor.accountId(), pageSize, offset);
        return new PageResult<>(rows.stream().map(ProfileVehicleService::vehicle).toList(), count, page, pageSize);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VehicleView bind(CurrentActor actor, String plateNo, String model, BigDecimal batteryCapacityKwh,
                            BigDecimal maxChargePowerKw, boolean fastChargeSupported) {
        lockOwner(actor);
        return bindVehicle(actor.memberUserId(), plateNo, model, batteryCapacityKwh, maxChargePowerKw, fastChargeSupported);
    }

    // Caller has locked the owner, or has just created the member in the same transaction.
    VehicleView bindVehicle(Long userId, String plateNo, String model, BigDecimal batteryCapacityKwh,
                            BigDecimal maxChargePowerKw, boolean fastChargeSupported) {
        var plate = plateNo == null ? "" : plateNo.trim().toUpperCase(Locale.ROOT);
        if (!plate.matches("[\\p{IsHan}A-Z0-9·-]{2,20}")) {
            throw BusinessException.invalid("plateNo 格式无效");
        }
        if (model == null || model.isBlank() || model.length() > 50
                || !positiveDecimal(batteryCapacityKwh) || !positiveDecimal(maxChargePowerKw)) {
            throw BusinessException.invalid("车辆型号、电池容量或充电功率无效");
        }
        sensitive.requireKeys();
        var hash = sensitive.hmac(plate);
        var vehicle = mapper.lockVehicleByHash(hash);
        try {
            if (vehicle == null) {
                var created = new ProfileVehicleMapper.NewVehicle(hash, sensitive.encrypt(plate),
                        plate.substring(0, 1) + "****" + plate.substring(plate.length() - 1), model.trim(),
                        batteryCapacityKwh, maxChargePowerKw, fastChargeSupported);
                mapper.insertVehicle(created);
                vehicle = mapper.lockVehicle(created.getId());
            }
            if (!"ACTIVE".equals(vehicle.status())) {
                throw BusinessException.conflict("STATE_CONFLICT", "车辆当前不可绑定");
            }
            if (mapper.activeBinding(vehicle.id()) != null) {
                throw BusinessException.conflict("STATE_CONFLICT", "车辆已有有效绑定");
            }
            var now = now();
            var previousEnd = mapper.lastUnboundAt(vehicle.id());
            if (previousEnd != null && previousEnd.isAfter(now)) {
                throw BusinessException.conflict("STATE_CONFLICT", "车辆历史绑定时间晚于当前时间");
            }
            var binding = new ProfileVehicleMapper.NewBinding(vehicle.id(), userId, now);
            mapper.insertBinding(binding);
            return vehicle(vehicle, binding.getId(), now);
        } catch (DuplicateKeyException failure) {
            throw BusinessException.conflict("STATE_CONFLICT", "车辆已有有效绑定或正在被绑定");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VehicleUnboundView unbind(CurrentActor actor, Long bindingId) {
        lockOwner(actor);
        if (bindingId == null || bindingId <= 0) {
            throw BusinessException.invalid("bindingId 必须为正数");
        }
        var binding = mapper.ownedBinding(actor.memberUserId(), bindingId, false);
        if (binding == null) {
            throw BusinessException.notFound("车辆绑定不存在");
        }
        mapper.lockVehicle(binding.vehicleId());
        binding = mapper.ownedBinding(actor.memberUserId(), bindingId, true);
        if (binding == null || !"ACTIVE".equals(binding.status())) {
            throw BusinessException.conflict("STATE_CONFLICT", "车辆绑定已结束");
        }
        if (mapper.hasActiveOrder(binding.vehicleId())) {
            throw BusinessException.conflict("STATE_CONFLICT", "车辆存在进行中或待审核订单");
        }
        var at = now();
        if (!at.isAfter(binding.boundAt())) {
            at = binding.boundAt().plusNanos(1_000_000);
        }
        if (mapper.endBinding(bindingId, actor.memberUserId(), at) != 1) {
            throw BusinessException.conflict("STATE_CONFLICT", "车辆绑定状态已变化");
        }
        return new VehicleUnboundView(bindingId, "ENDED", at.toInstant(ZoneOffset.UTC));
    }

    private void lockOwner(CurrentActor actor) {
        requireOwner(actor);
        var member = mapper.lockMember(actor.memberUserId());
        if (member == null || !Objects.equals(member.accountId(), actor.accountId())) {
            throw new AccessDeniedException("Member identity required");
        }
        if (!"ACTIVE".equals(member.status())) {
            throw BusinessException.conflict("STATE_CONFLICT", "会员当前不可修改资料");
        }
    }

    private void requireOwner(CurrentActor actor) {
        identity.requirePermission(actor, "membership:self", null);
        if (actor.memberUserId() == null || actor.accountId() == null) {
            throw new AccessDeniedException("Member identity required");
        }
    }

    private ProfileRow requireProfile(CurrentActor actor) {
        var profile = mapper.findProfile(actor.memberUserId(), actor.accountId());
        if (profile == null) {
            throw BusinessException.notFound("会员不存在");
        }
        return profile;
    }

    private static boolean positiveDecimal(BigDecimal value) {
        return value != null && value.signum() > 0 && value.scale() <= 2 && value.precision() <= 6;
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    private static MemberProfile profile(ProfileRow row) {
        return new MemberProfile(row.id(), row.accountId(), row.phoneMask(), row.realNameStatus(), row.memberLevel(),
                row.registerChannel(), row.registeredAt().toInstant(ZoneOffset.UTC), row.fleetId(),
                row.memberMonthlyLimit(), row.status());
    }

    private static VehicleView vehicle(BoundVehicleRow row) {
        return new VehicleView(row.id(), row.bindingId(), row.plateMask(), row.model(), row.batteryCapacityKwh(),
                row.maxChargePowerKw(), row.fastChargeSupported(), row.status(), row.boundAt().toInstant(ZoneOffset.UTC));
    }

    private static VehicleView vehicle(VehicleRow row, Long bindingId, LocalDateTime boundAt) {
        return new VehicleView(row.id(), bindingId, row.plateMask(), row.model(), row.batteryCapacityKwh(),
                row.maxChargePowerKw(), row.fastChargeSupported(), row.status(), boundAt.toInstant(ZoneOffset.UTC));
    }
}
