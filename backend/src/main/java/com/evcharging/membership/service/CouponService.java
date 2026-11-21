package com.evcharging.membership.service;

import com.evcharging.common.BusinessException;
import com.evcharging.membership.dto.PageResult;
import com.evcharging.membership.dto.Coupon;
import com.evcharging.membership.dto.CouponActivity;
import com.evcharging.membership.dto.CouponIssueBatch;
import com.evcharging.membership.dto.CouponResult;
import com.evcharging.membership.dto.CouponTarget;
import com.evcharging.membership.dto.CurrentActor;
import com.evcharging.membership.mapper.CouponMapper;
import com.evcharging.membership.mapper.CouponMapper.ActivityRow;
import com.evcharging.membership.mapper.CouponMapper.IssueRow;
import com.evcharging.membership.mapper.CouponMapper.MemberRow;
import com.evcharging.membership.service.facade.IdentityFacade;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class CouponService {
    private static final Set<String> ISSUE_STATUSES = Set.of("UNUSED", "USED", "EXPIRED", "REVOKED");
    private static final Set<String> ACTIVITY_STATUSES = Set.of("DRAFT", "ACTIVE", "PAUSED", "ENDED");
    private static final Set<String> LEVELS = Set.of("NORMAL", "SILVER", "GOLD", "PLATINUM");
    private final CouponMapper mapper;
    private final IdentityFacade identity;

    public CouponService(CouponMapper mapper, IdentityFacade identity) {
        this.mapper = mapper;
        this.identity = identity;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<Coupon> coupons(CurrentActor actor, String status, Long stationId, BigDecimal orderAmount,
                                      int page, int pageSize, long offset) {
        requireAccount(actor);
        identity.requirePermission(actor, "membership:self", null);
        if (actor.memberUserId() == null) {
            throw new AccessDeniedException("Member identity required");
        }
        if (status != null && !ISSUE_STATUSES.contains(status)) {
            throw BusinessException.invalid("status 无效");
        }
        if (stationId != null) {
            positiveId(stationId, "stationId");
        }
        if (orderAmount != null) {
            orderAmount = money(orderAmount, 12, false, "orderAmount");
        }
        var level = mapper.memberLevel(actor.memberUserId());
        if (level == null) {
            throw BusinessException.notFound("会员不存在");
        }
        var now = Instant.now();
        var requestedAmount = orderAmount;
        var items = mapper.pageCoupons(actor.memberUserId(), status, offset, pageSize).stream()
                .map(issue -> view(issue, level, stationId, requestedAmount, now)).toList();
        return new PageResult<>(items, mapper.countCoupons(actor.memberUserId(), status), page, pageSize);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CouponActivity> activities(CurrentActor actor, String status,
                                                  int page, int pageSize, long offset) {
        requireManager(actor);
        if (status != null && !ACTIVITY_STATUSES.contains(status)) {
            throw BusinessException.invalid("status 无效");
        }
        var rows = mapper.pageActivities(status, offset, pageSize);
        var stats = rows.isEmpty() ? Map.<Long, CouponMapper.ActivityStats>of()
                : mapper.activityStats(rows.stream().map(ActivityRow::id).toList()).stream()
                    .collect(java.util.stream.Collectors.toMap(CouponMapper.ActivityStats::activityId, value -> value));
        var items = rows.stream().map(row -> view(row, Objects.requireNonNull(stats.get(row.id()), "Activity statistics missing"))).toList();
        return new PageResult<>(items, mapper.countActivities(status), page, pageSize);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CouponTarget> targets(CurrentActor actor, Long activityId, String keyword,
                                                       int page, int pageSize, long offset) {
        requireManager(actor);
        var activity = requireActivity(positiveId(activityId, "activityId"), false);
        if (keyword != null && !keyword.matches("[0-9*+\\-]{0,30}")) throw BusinessException.invalid("检索条件无效");
        var items = mapper.targets(activity, keyword, offset, pageSize).stream()
                .map(row -> new CouponTarget(row.userId(), row.phoneMask(), row.memberLevel(), row.fleetId())).toList();
        return new PageResult<>(items,
                mapper.targetCount(activity, keyword), page, pageSize);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CouponActivity createActivity(CurrentActor actor, CouponActivity.Draft draft) {
        requireManager(actor);
        if (draft == null || draft.activityName() == null || draft.activityName().isBlank()
                || draft.activityName().length() > 100 || draft.totalQuota() <= 0) {
            throw BusinessException.invalid("活动名称或发放总量无效");
        }
        var faceValue = money(draft.faceValue(), 10, true, "faceValue");
        var threshold = money(draft.thresholdAmount(), 10, false, "thresholdAmount");
        var validFrom = utcInput(draft.validFrom());
        var validTo = utcInput(draft.validTo());
        if (!validFrom.isBefore(validTo)) {
            throw timeError();
        }
        if (draft.targetMemberLevel() != null && !LEVELS.contains(draft.targetMemberLevel())) {
            throw BusinessException.invalid("targetMemberLevel 无效");
        }
        checkDescription(draft.targetRule());
        checkDescription(draft.redeemRule());
        if (draft.applicableStationId() != null
                && mapper.stationExists(positiveId(draft.applicableStationId(), "applicableStationId")) == 0) {
            throw BusinessException.notFound("场站不存在");
        }
        if (draft.targetFleetId() != null
                && mapper.fleetExists(positiveId(draft.targetFleetId(), "targetFleetId")) == 0) {
            throw BusinessException.notFound("车队不存在");
        }
        if (draft.targetUserId() != null
                && mapper.memberExists(positiveId(draft.targetUserId(), "targetUserId")) == 0) {
            throw BusinessException.notFound("会员不存在");
        }
        Map<String, Object> row = new HashMap<>();
        row.put("activityName", draft.activityName().trim());
        row.put("faceValue", faceValue);
        row.put("thresholdAmount", threshold);
        row.put("applicableStationId", draft.applicableStationId());
        row.put("targetMemberLevel", draft.targetMemberLevel());
        row.put("targetFleetId", draft.targetFleetId());
        row.put("targetUserId", draft.targetUserId());
        row.put("targetRule", draft.targetRule());
        row.put("validFrom", validFrom);
        row.put("validTo", validTo);
        row.put("totalQuota", draft.totalQuota());
        row.put("redeemRule", draft.redeemRule());
        row.put("createdBy", actor.accountId());
        row.put("createdAt", utcNow());
        mapper.insertActivity(row);
        return activityView(requireActivity(generatedId(row), false));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CouponActivity changeStatus(CurrentActor actor, Long activityId, String status) {
        requireManager(actor);
        positiveId(activityId, "activityId");
        if (!Set.of("ACTIVE", "PAUSED", "ENDED").contains(status)) {
            throw BusinessException.invalid("status 无效");
        }
        var activity = requireActivity(activityId, true);
        boolean allowed = switch (activity.status()) {
            case "DRAFT" -> "ACTIVE".equals(status) || "ENDED".equals(status);
            case "ACTIVE" -> "PAUSED".equals(status) || "ENDED".equals(status);
            case "PAUSED" -> "ACTIVE".equals(status) || "ENDED".equals(status);
            default -> false;
        };
        var now = utcNow();
        if (!allowed || ("ACTIVE".equals(status) && !now.isBefore(activity.validTo()))) {
            throw BusinessException.conflict("STATE_CONFLICT", "活动状态不可转换或有效期已结束");
        }
        mapper.updateActivityStatus(activityId, status, now);
        return activityView(requireActivity(activityId, false));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CouponIssueBatch issue(CurrentActor actor, Long activityId, List<Long> userIds) {
        requireManager(actor);
        positiveId(activityId, "activityId");
        if (userIds == null || userIds.isEmpty() || userIds.size() > 100) {
            throw BusinessException.invalid("userIds 数量须为 1–100");
        }
        var sorted = new TreeSet<Long>();
        for (var userId : userIds) {
            if (!sorted.add(positiveId(userId, "userId"))) {
                throw BusinessException.invalid("userIds 不允许重复");
            }
        }
        List<MemberRow> members = new ArrayList<>();
        for (var userId : sorted) {
            var member = mapper.lockMember(userId);
            if (member == null) {
                throw BusinessException.notFound("会员不存在");
            }
            members.add(member);
        }
        var activity = requireActivity(activityId, true);
        var now = utcNow();
        if (!"ACTIVE".equals(activity.status()) || now.isBefore(activity.validFrom())
                || !now.isBefore(activity.validTo())
                || activity.totalQuota() - activity.issuedCount() < members.size()) {
            throw BusinessException.conflict("STATE_CONFLICT", "活动不可发券或剩余额度不足");
        }
        for (var member : members) {
            if (!"ACTIVE".equals(member.status())
                    || (activity.targetMemberLevel() != null
                    && !activity.targetMemberLevel().equals(member.memberLevel()))
                    || (activity.targetFleetId() != null
                    && !activity.targetFleetId().equals(member.fleetId()))
                    || (activity.targetUserId() != null && !activity.targetUserId().equals(member.id()))) {
                throw BusinessException.conflict("COUPON_UNAVAILABLE", "会员不符合发券目标");
            }
        }
        List<Coupon> items = new ArrayList<>();
        for (var member : members) {
            Map<String, Object> row = new HashMap<>();
            row.put("activityId", activity.id());
            row.put("userId", member.id());
            row.put("couponCode", UUID.randomUUID().toString().replace("-", ""));
            row.put("faceValueSnapshot", activity.faceValue());
            row.put("thresholdSnapshot", activity.thresholdAmount());
            row.put("validFrom", activity.validFrom());
            row.put("validTo", activity.validTo());
            row.put("applicableStationIdSnapshot", activity.applicableStationId());
            row.put("targetMemberLevelSnapshot", activity.targetMemberLevel());
            row.put("issuedAt", now);
            row.put("issuedBy", actor.accountId());
            mapper.insertIssue(row);
            var issue = new IssueRow(generatedId(row), activity.id(), member.id(), (String) row.get("couponCode"),
                    activity.faceValue(), activity.thresholdAmount(), activity.validFrom(), activity.validTo(),
                    activity.applicableStationId(), activity.targetMemberLevel(), "UNUSED", now);
            items.add(view(issue, member.memberLevel(), null, null, instant(now)));
        }
        if (mapper.incrementIssuedCount(activityId, members.size(), now) != 1) {
            throw BusinessException.conflict("STATE_CONFLICT", "活动剩余额度不足");
        }
        return new CouponIssueBatch(items, members.size());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public CouponResult redeemCoupon(Long userId, Long orderId, Long stationId, Long issueId,
                                     BigDecimal orderAmount, Instant at, CurrentActor actor) {
        requireAccount(actor);
        positiveId(userId, "userId");
        positiveId(orderId, "orderId");
        positiveId(stationId, "stationId");
        positiveId(issueId, "issueId");
        var amount = money(orderAmount, 12, false, "orderAmount");
        if (at == null) {
            throw timeError();
        }
        var storedAt = utcInput(at.truncatedTo(ChronoUnit.MILLIS));
        var order = mapper.order(orderId);
        if (order == null || !userId.equals(order.userId()) || !stationId.equals(order.stationId())) {
            throw BusinessException.notFound("订单或场站不匹配");
        }
        if (userId.equals(actor.memberUserId())) {
            identity.requirePermission(actor, "orders:self", null);
        } else {
            identity.requirePermission(actor, "billing:manage", order.operatorId());
        }
        var issue = mapper.lockIssue(issueId);
        if (issue == null || !userId.equals(issue.userId())) {
            throw BusinessException.conflict("COUPON_UNAVAILABLE", "优惠券不可用");
        }
        var reason = unavailableReason(issue, order.memberLevel(), stationId, amount, at);
        if (reason != null || mapper.redemptionForOrder(orderId) != null) {
            throw BusinessException.conflict("COUPON_UNAVAILABLE", "优惠券或订单不可核销");
        }
        // The shared contract permits a zero-value order, while the existing redemption
        // table requires a strictly positive redeemed_amount. Do not write an invalid row.
        if (amount.signum() == 0) {
            throw BusinessException.conflict("STATE_CONFLICT", "零元订单核销口径尚待协调");
        }
        var discount = issue.faceValueSnapshot().min(amount).setScale(2, RoundingMode.UNNECESSARY);
        Map<String, Object> row = new HashMap<>();
        row.put("issueId", issueId);
        row.put("orderId", orderId);
        row.put("redeemedAmount", discount);
        row.put("orderAmount", amount);
        row.put("redeemedAt", storedAt);
        row.put("redeemedBy", actor.accountId());
        try {
            mapper.insertRedemption(row);
        } catch (DuplicateKeyException failure) {
            throw BusinessException.conflict("COUPON_UNAVAILABLE", "优惠券或订单已核销");
        }
        mapper.markIssueUsed(issueId);
        return new CouponResult(issueId, discount, generatedId(row));
    }

    private ActivityRow requireActivity(Long activityId, boolean lock) {
        var activity = mapper.activity(activityId, lock);
        if (activity == null) {
            throw BusinessException.notFound("优惠活动不存在");
        }
        return activity;
    }

    private void requireManager(CurrentActor actor) {
        requireAccount(actor);
        identity.requirePermission(actor, "membership:manage", null);
    }

    private static void requireAccount(CurrentActor actor) {
        if (actor == null || actor.accountId() == null || actor.accountId() <= 0) {
            throw new org.springframework.security.authentication.InsufficientAuthenticationException("Authentication required");
        }
    }

    private static Long positiveId(Long value, String field) {
        if (value == null || value <= 0) {
            throw BusinessException.invalid(field + " 必须为正数");
        }
        return value;
    }

    private static BigDecimal money(BigDecimal value, int precision, boolean positive, String field) {
        try {
            if (value == null || value.scale() > 2 || value.signum() < 0 || (positive && value.signum() == 0)) {
                throw BusinessException.invalid(field + " 金额无效");
            }
            var result = value.setScale(2, RoundingMode.UNNECESSARY);
            if (result.precision() > precision) {
                throw BusinessException.invalid(field + " 超出允许精度");
            }
            return result;
        } catch (ArithmeticException failure) {
            throw BusinessException.invalid(field + " 金额精度无效");
        }
    }

    private static void checkDescription(String value) {
        if (value != null && value.length() > 500) {
            throw BusinessException.invalid("规则说明不能超过 500 个字符");
        }
    }

    private static LocalDateTime utcInput(Instant value) {
        try {
            if (value == null || value.getNano() % 1_000_000 != 0) {
                throw timeError();
            }
            var utc = LocalDateTime.ofInstant(value, ZoneOffset.UTC);
            if (utc.getYear() < 1000 || utc.getYear() > 9999) {
                throw timeError();
            }
            return utc;
        } catch (DateTimeException failure) {
            throw timeError();
        }
    }

    private static BusinessException timeError() {
        return new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TIME_RANGE", "时间范围或精度无效");
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(Instant.now().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime value) {
        return value.toInstant(ZoneOffset.UTC);
    }

    private static Long generatedId(Map<String, Object> row) {
        return ((Number) Objects.requireNonNull(row.get("id"), "Generated id missing")).longValue();
    }

    private CouponActivity activityView(ActivityRow activity) {
        var stats = mapper.activityStats(List.of(activity.id()));
        if (stats.size() != 1) throw new IllegalStateException("Activity statistics missing");
        return view(activity, stats.get(0));
    }

    private static CouponActivity view(ActivityRow activity, CouponMapper.ActivityStats stats) {
        return new CouponActivity(activity.id(), activity.activityName(), activity.faceValue(),
                activity.thresholdAmount(), activity.applicableStationId(), activity.targetMemberLevel(),
                activity.targetFleetId(), activity.targetUserId(), activity.targetRule(), instant(activity.validFrom()),
                instant(activity.validTo()), activity.totalQuota(), activity.issuedCount(), stats.actualIssuedCount(),
                stats.redeemedCount(), stats.redemptionRatePct(), activity.issuedCount() == stats.actualIssuedCount(), activity.redeemRule(),
                activity.status(), activity.createdBy(), instant(activity.createdAt()), instant(activity.updatedAt()));
    }

    private static Coupon view(IssueRow issue, String memberLevel, Long stationId, BigDecimal amount, Instant at) {
        var reason = stationId == null || amount == null ? null
                : unavailableReason(issue, memberLevel, stationId, amount, at);
        Boolean eligible = stationId == null || amount == null ? null : reason == null;
        return new Coupon(issue.id(), issue.activityId(), issue.userId(), issue.couponCode(),
                issue.faceValueSnapshot(), issue.thresholdSnapshot(), instant(issue.validFrom()), instant(issue.validTo()),
                issue.applicableStationIdSnapshot(), issue.targetMemberLevelSnapshot(), issue.status(),
                instant(issue.issuedAt()), eligible, reason);
    }

    private static String unavailableReason(IssueRow issue, String level, Long stationId, BigDecimal amount,
                                            Instant at) {
        if (!"UNUSED".equals(issue.status())) {
            return "NOT_UNUSED";
        }
        if (at.isBefore(instant(issue.validFrom())) || !at.isBefore(instant(issue.validTo()))) {
            return "OUT_OF_VALIDITY";
        }
        if (issue.applicableStationIdSnapshot() != null && !issue.applicableStationIdSnapshot().equals(stationId)) {
            return "STATION_MISMATCH";
        }
        if (issue.targetMemberLevelSnapshot() != null && !issue.targetMemberLevelSnapshot().equals(level)) {
            return "LEVEL_MISMATCH";
        }
        if (amount.compareTo(issue.thresholdSnapshot()) < 0) {
            return "THRESHOLD_NOT_MET";
        }
        return null;
    }
}
