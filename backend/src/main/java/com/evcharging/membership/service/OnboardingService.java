package com.evcharging.membership.service;

import com.evcharging.common.BusinessException;
import com.evcharging.membership.dto.PageResult;
import com.evcharging.common.SensitiveFields;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.dto.VerificationView;
import com.evcharging.membership.mapper.CouponMapper;
import com.evcharging.membership.mapper.OnboardingMapper;
import com.evcharging.membership.service.facade.IdentityFacade;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class OnboardingService {
    private final OnboardingMapper mapper;
    private final CouponMapper coupons;
    private final CouponService couponService;
    private final SensitiveFields sensitive;
    private final IdentityFacade identity;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();

    public OnboardingService(OnboardingMapper mapper, CouponMapper coupons, CouponService couponService,
                             SensitiveFields sensitive, IdentityFacade identity) {
        this.mapper = mapper; this.coupons = coupons; this.couponService = couponService;
        this.sensitive = sensitive; this.identity = identity;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Long register(String username, String password) {
        return createAccount(username, password, null, "WEB");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Long createAccount(String username, String password, Long fleetId, String channel) {
        if (username == null || !username.matches("[A-Za-z0-9_.-]{3,50}") || password == null
                || password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw BusinessException.invalid("用户名须为 3–50 位字母、数字或 ._-；密码须为 8–72 字节");
        }
        Long role = mapper.ownerRole();
        if (role == null) throw BusinessException.conflict("STATE_CONFLICT", "会员角色尚未配置");
        try {
            Map<String, Object> account = new HashMap<>();
            account.put("username", username); account.put("passwordHash", passwords.encode(password));
            mapper.insertAccount(account);
            Long accountId = ((Number) account.get("id")).longValue();
            Map<String, Object> member = new HashMap<>();
            member.put("accountId", accountId); member.put("channel", channel); member.put("at", now()); member.put("fleetId", fleetId);
            mapper.insertMember(member);
            Long userId = ((Number) member.get("id")).longValue();
            mapper.insertWallet(userId); mapper.insertRole(accountId, role); mapper.insertOnboarding(userId);
            return userId;
        } catch (DuplicateKeyException failure) {
            throw BusinessException.conflict("STATE_CONFLICT", "账号信息已存在");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VerificationView submit(CurrentActor actor, String name, String document) {
        identity.requirePermission(actor, "membership:self", null);
        if (actor.memberUserId() == null) throw new AccessDeniedException("Member required");
        var member = mapper.lockMember(actor.memberUserId());
        if (member == null || !Objects.equals(member.accountId(), actor.accountId())) throw new AccessDeniedException("Member mismatch");
        if (!"ACTIVE".equals(member.status()) || !List.of("UNVERIFIED", "REJECTED").contains(member.realNameStatus()))
            throw BusinessException.conflict("STATE_CONFLICT", "当前实名状态不能提交");
        String normalizedName = name == null ? "" : name.trim();
        String normalizedDocument = document == null ? "" : document.trim().toUpperCase(java.util.Locale.ROOT);
        if (normalizedName.length() < 2 || normalizedName.length() > 50 || !normalizedDocument.matches("[A-Z0-9]{6,32}"))
            throw BusinessException.invalid("姓名或证件号码格式无效");
        sensitive.requireKeys();
        Map<String, Object> row = new HashMap<>();
        row.put("userId", member.id()); row.put("nameCipher", sensitive.encrypt(normalizedName));
        row.put("nameMask", normalizedName.substring(0, 1) + "**");
        row.put("documentCipher", sensitive.encrypt(normalizedDocument));
        row.put("documentMask", "****" + normalizedDocument.substring(normalizedDocument.length() - 4));
        row.put("documentHash", sensitive.hmac(normalizedDocument)); row.put("at", now());
        mapper.insertVerification(row); mapper.setMemberRealNameStatus(member.id(), "PENDING");
        return view(mapper.verification(((Number) row.get("id")).longValue(), false));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<VerificationView> pending(CurrentActor actor, int page, int size, long offset) {
        identity.requirePermission(actor, "membership:manage", null);
        return new PageResult<>(mapper.pending(offset, size).stream().map(OnboardingService::view).toList(), mapper.pendingCount(), page, size);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VerificationView review(CurrentActor actor, Long id, String decision, String note) {
        identity.requirePermission(actor, "membership:manage", null);
        if (id == null || id <= 0 || !List.of("VERIFIED", "REJECTED").contains(decision) || (note != null && note.length() > 255))
            throw BusinessException.invalid("审核参数无效");
        var found = mapper.verification(id, false);
        if (found == null) throw BusinessException.notFound("实名申请不存在");
        var member = mapper.lockMember(found.userId());
        var application = mapper.verification(id, true);
        if (member == null || application == null) throw BusinessException.notFound("实名申请不存在");
        if (!"PENDING".equals(application.status())) {
            if (decision.equals(application.status())) return view(application);
            throw BusinessException.conflict("STATE_CONFLICT", "申请已审核");
        }
        if (Objects.equals(actor.accountId(), member.accountId())) throw new AccessDeniedException("Cannot review own application");
        if (!"ACTIVE".equals(member.status()) || !"PENDING".equals(member.realNameStatus()))
            throw BusinessException.conflict("STATE_CONFLICT", "会员状态已变化");
        if ("VERIFIED".equals(decision) && mapper.onboardingExists(member.id()) == 1 && mapper.onboardingIssue(member.id()) == null) {
            Long activityId = mapper.welcomeActivity(true);
            if (activityId == null) throw BusinessException.conflict("STATE_CONFLICT", "请先配置新人券活动");
            var issued = couponService.issue(actor, activityId, List.of(member.id()));
            if (issued.items().size() != 1 || mapper.recordWelcomeIssue(member.id(), issued.items().get(0).id()) != 1)
                throw BusinessException.conflict("STATE_CONFLICT", "新人券发放状态冲突");
        }
        mapper.setMemberRealNameStatus(member.id(), decision);
        if (mapper.review(id, decision, actor.accountId(), note, now()) != 1) throw BusinessException.conflict("STATE_CONFLICT", "申请已审核");
        return view(mapper.verification(id, false));
    }

    public Long welcomeActivity(CurrentActor actor) {
        identity.requirePermission(actor, "membership:manage", null);
        return mapper.welcomeActivity(false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Long setWelcomeActivity(CurrentActor actor, Long activityId) {
        identity.requirePermission(actor, "membership:manage", null);
        if (activityId == null || activityId <= 0) throw BusinessException.invalid("activityId 无效");
        mapper.welcomeActivity(true);
        var activity = coupons.activity(activityId, true);
        if (activity == null) throw BusinessException.notFound("活动不存在");
        var at = now();
        if (!"ACTIVE".equals(activity.status()) || at.isBefore(activity.validFrom()) || !at.isBefore(activity.validTo())
                || activity.issuedCount() >= activity.totalQuota() || activity.targetUserId() != null || activity.targetFleetId() != null
                || (activity.targetMemberLevel() != null && !"NORMAL".equals(activity.targetMemberLevel())))
            throw BusinessException.conflict("STATE_CONFLICT", "新人券活动须处于有效期内、有剩余额度且适用于普通新会员");
        if (mapper.setWelcomeActivity(activityId) != 1) throw BusinessException.conflict("STATE_CONFLICT", "新人券配置未初始化");
        return activityId;
    }

    private static LocalDateTime now() { return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS); }
    private static VerificationView view(OnboardingMapper.Verification v) {
        return new VerificationView(v.id(), v.userId(), v.nameMask(), v.documentMask(), v.status(),
                v.submittedAt().toInstant(ZoneOffset.UTC), v.reviewedAt() == null ? null : v.reviewedAt().toInstant(ZoneOffset.UTC),
                v.reviewedBy(), v.reviewNote());
    }
}
