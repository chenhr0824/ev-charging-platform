package com.evcharging.billing.service;

import com.evcharging.billing.dto.BillingRequests;
import com.evcharging.billing.dto.BillingViews;
import com.evcharging.billing.entity.ChargingRule;
import com.evcharging.billing.entity.ChargingTimePeriod;
import com.evcharging.billing.integration.BillingIntegrationMapper;
import com.evcharging.billing.mapper.ChargingRuleMapper;
import com.evcharging.common.BusinessException;
import com.evcharging.common.PageSupport;
import com.evcharging.common.PageResult;
import com.evcharging.common.TimeSupport;
import com.evcharging.security.CurrentActor;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChargingRuleService {
    private static final LocalDateTime OPEN_ENDED = LocalDateTime.of(9999, 12, 31, 23, 59, 59);

    private final ChargingRuleMapper ruleMapper;
    private final BillingIntegrationMapper integrationMapper;
    private final BillingAccess access;

    public ChargingRuleService(ChargingRuleMapper ruleMapper,
                               BillingIntegrationMapper integrationMapper,
                               BillingAccess access) {
        this.ruleMapper = ruleMapper;
        this.integrationMapper = integrationMapper;
        this.access = access;
    }

    public List<BillingViews.TimePeriod> timePeriods(Long stationId) {
        return ruleMapper.selectTimePeriods(stationId).stream()
                .map(period -> new BillingViews.TimePeriod(period.id, period.timeType,
                        period.startTime, period.endTime))
                .toList();
    }

    public PageResult<BillingViews.ChargingRule> list(CurrentActor actor, Long stationId, String timeType,
                                                       OffsetDateTime effectiveAt, Integer page, Integer pageSize) {
        access.requireBillingManage(actor);
        if (stationId == null) {
            throw BusinessException.validation("stationId 必填");
        }
        Long operatorId = integrationMapper.selectStationOperator(stationId);
        if (operatorId == null) {
            throw BusinessException.notFound("场站不存在");
        }
        access.requireOperator(actor, operatorId);
        int currentPage = PageSupport.page(page);
        int size = PageSupport.pageSize(pageSize);
        LocalDateTime at = effectiveAt == null ? null : TimeSupport.toDatabase(effectiveAt.toInstant());
        List<BillingViews.ChargingRule> items = ruleMapper
                .selectPage(stationId, timeType, at, PageSupport.offset(currentPage, size), size)
                .stream().map(this::view).toList();
        long total = ruleMapper.countPage(stationId, timeType, at);
        return new PageResult<>(items, total, currentPage, size);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BillingViews.ChargingRule create(CurrentActor actor, BillingRequests.CreateRule request) {
        access.requireBillingManage(actor);
        Long operatorId = integrationMapper.selectStationOperator(request.stationId());
        if (operatorId == null) {
            throw BusinessException.notFound("场站不存在");
        }
        access.requireOperator(actor, operatorId);

        Instant fromInstant = request.effectiveFrom().toInstant();
        Instant toInstant = request.effectiveTo() == null ? null : request.effectiveTo().toInstant();
        if (toInstant != null && !toInstant.isAfter(fromInstant)) {
            throw BusinessException.invalidTimeRange("失效时间必须晚于生效时间");
        }
        LocalDateTime from = TimeSupport.toDatabase(fromInstant);
        LocalDateTime to = toInstant == null ? OPEN_ENDED : TimeSupport.toDatabase(toInstant);
        if (ruleMapper.countOverlap(request.stationId(), request.timeType(), from, to) > 0) {
            throw BusinessException.conflict("PRICING_RULE_OVERLAP", "同场站同时段规则的有效区间重叠");
        }

        ChargingRule rule = new ChargingRule();
        rule.stationId = request.stationId();
        rule.timeType = request.timeType();
        Integer max = ruleMapper.selectMaxVersion(request.stationId(), request.timeType());
        rule.versionNo = max == null ? 1 : max + 1;
        rule.electricityPrice = request.electricityPrice().setScale(4, RoundingMode.HALF_UP);
        rule.serviceFeePrice = request.serviceFeePrice().setScale(4, RoundingMode.HALF_UP);
        rule.serviceFeeMode = request.serviceFeeMode();
        rule.freeMinutes = request.freeMinutes() == null ? 0 : request.freeMinutes();
        rule.minimumAmount = request.minimumAmount() == null
                ? new BigDecimal("0.00") : request.minimumAmount().setScale(2, RoundingMode.HALF_UP);
        rule.effectiveFrom = from;
        rule.effectiveTo = toInstant == null ? null : TimeSupport.toDatabase(toInstant);
        try {
            ruleMapper.insert(rule);
        } catch (DuplicateKeyException failure) {
            throw BusinessException.conflict("VERSION_CONFLICT", "规则版本已变化，请重试");
        }
        ChargingRule saved = ruleMapper.selectById(rule.id);
        return view(saved);
    }

    public PricingContext loadPricingContext(long stationId, Instant from, Instant to) {
        List<BillingCalculator.Period> periods = ruleMapper.selectTimePeriods(stationId).stream()
                .map(period -> {
                    TimeSupport.ParsedTime start = TimeSupport.parseTime(period.startTime);
                    TimeSupport.ParsedTime end = TimeSupport.parseTime(period.endTime);
                    return new BillingCalculator.Period(period.timeType, start.time(), end.time(),
                            end.endOfDay());
                })
                .toList();
        List<BillingCalculator.Rule> rules = ruleMapper
                .selectRulesForBilling(stationId, TimeSupport.toDatabase(from), TimeSupport.toDatabase(to))
                .stream()
                .map(rule -> new BillingCalculator.Rule(rule.id, rule.timeType, rule.electricityPrice,
                        rule.serviceFeePrice, rule.serviceFeeMode, rule.freeMinutes, rule.minimumAmount,
                        TimeSupport.toInstant(rule.effectiveFrom),
                        rule.effectiveTo == null ? null : TimeSupport.toInstant(rule.effectiveTo)))
                .toList();
        return new PricingContext(periods, rules);
    }

    public record PricingContext(List<BillingCalculator.Period> periods,
                                 List<BillingCalculator.Rule> rules) {
    }

    private BillingViews.ChargingRule view(ChargingRule rule) {
        return new BillingViews.ChargingRule(rule.id, rule.stationId, rule.timeType, rule.versionNo,
                rule.electricityPrice == null ? null : rule.electricityPrice.setScale(4, RoundingMode.HALF_UP),
                rule.serviceFeePrice == null ? null : rule.serviceFeePrice.setScale(4, RoundingMode.HALF_UP),
                rule.serviceFeeMode, rule.freeMinutes,
                rule.minimumAmount == null ? null : rule.minimumAmount.setScale(2, RoundingMode.HALF_UP),
                rule.effectiveFrom == null ? null : TimeSupport.toClient(rule.effectiveFrom),
                rule.effectiveTo == null ? null : TimeSupport.toClient(rule.effectiveTo),
                rule.createdAt == null ? null : TimeSupport.toClient(rule.createdAt));
    }
}
