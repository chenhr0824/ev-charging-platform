package com.evcharging.billing.service;

import com.evcharging.common.BusinessException;
import com.evcharging.common.TimeSupport;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

/**
 * 分时计费核心：在峰谷、日期和规则生效边界拆连续片段，电量按片段时长分摊，
 * 金额 HALF_UP 到分；BY_DURATION 的免费分钟从订单起点累计；起步金额补入末片段。
 *
 * 纯计算组件，不访问数据库，便于单元测试。
 */
@Component
public class BillingCalculator {

    public record Period(String timeType, LocalTime start, LocalTime end, boolean endOfDay) {
    }

    public record Rule(long ruleId, String timeType, BigDecimal electricityPrice,
                       BigDecimal serviceFeePrice, String serviceFeeMode, int freeMinutes,
                       BigDecimal minimumAmount, Instant effectiveFrom, Instant effectiveTo) {
    }

    public record Segment(int segmentNo, String timeType, Instant start, Instant end, long ruleId,
                          BigDecimal energyKwh, BigDecimal electricityPriceSnapshot,
                          String serviceFeeModeSnapshot, BigDecimal serviceFeePriceSnapshot,
                          BigDecimal electricityAmount, BigDecimal serviceFeeAmount,
                          BigDecimal totalAmount) {
    }

    public record Result(boolean missingRule, List<Segment> segments, BigDecimal totalAmount) {
    }

    public Result calculate(Instant start, Instant end, BigDecimal totalEnergy,
                            List<Period> periods, List<Rule> rules) {
        if (!end.isAfter(start)) {
            throw BusinessException.invalidTimeRange("结束时间必须晚于开始时间");
        }
        BigDecimal energy = totalEnergy == null ? BigDecimal.ZERO : totalEnergy;
        if (energy.signum() < 0) {
            throw BusinessException.validation("订单电量不能为负数");
        }
        if (periods == null || periods.isEmpty()) {
            return new Result(true, List.of(), BigDecimal.ZERO.setScale(2));
        }

        List<Instant> boundaries = boundaries(start, end, periods, rules);
        long totalMillis = Duration.between(start, end).toMillis();
        List<Interval> intervals = new ArrayList<>();
        for (int i = 0; i < boundaries.size() - 1; i++) {
            Instant from = boundaries.get(i);
            Instant to = boundaries.get(i + 1);
            if (!to.isAfter(from)) {
                continue;
            }
            Period period = periodAt(from, periods);
            Rule rule = period == null ? null : ruleAt(from, period.timeType(), rules);
            if (period == null || rule == null) {
                return new Result(true, List.of(), BigDecimal.ZERO.setScale(2));
            }
            intervals.add(new Interval(from, to, period.timeType(), rule,
                    Duration.between(from, to).toMillis()));
        }
        if (intervals.isEmpty()) {
            return new Result(true, List.of(), BigDecimal.ZERO.setScale(2));
        }

        BigDecimal[] energies = allocateEnergy(energy, intervals, totalMillis);
        Period startPeriod = periodAt(start, periods);
        Rule startRule = startPeriod == null ? null : ruleAt(start, startPeriod.timeType(), rules);
        BigDecimal freeRemaining = BigDecimal.valueOf(startRule == null ? 0 : startRule.freeMinutes());
        List<Segment> segments = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (int i = 0; i < intervals.size(); i++) {
            Interval interval = intervals.get(i);
            Rule rule = interval.rule();
            BigDecimal segEnergy = energies[i];
            BigDecimal electricity = segEnergy.multiply(rule.electricityPrice())
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal service;
            if ("BY_DURATION".equals(rule.serviceFeeMode())) {
                BigDecimal minutes = BigDecimal.valueOf(interval.millis())
                        .divide(BigDecimal.valueOf(60000), 6, RoundingMode.HALF_UP);
                BigDecimal free = freeRemaining.min(minutes);
                BigDecimal billable = minutes.subtract(free);
                freeRemaining = freeRemaining.subtract(free);
                service = billable.multiply(rule.serviceFeePrice())
                        .setScale(2, RoundingMode.HALF_UP);
            } else {
                service = segEnergy.multiply(rule.serviceFeePrice())
                        .setScale(2, RoundingMode.HALF_UP);
            }
            BigDecimal segmentTotal = electricity.add(service);
            total = total.add(segmentTotal);
            segments.add(new Segment(i + 1, interval.timeType(), interval.start(), interval.end(),
                    rule.ruleId(), segEnergy, rule.electricityPrice().setScale(4, RoundingMode.HALF_UP),
                    rule.serviceFeeMode(), rule.serviceFeePrice().setScale(4, RoundingMode.HALF_UP),
                    electricity, service, segmentTotal));
        }

        BigDecimal minimum = startRule == null ? BigDecimal.ZERO : startRule.minimumAmount();
        if (minimum != null && total.compareTo(minimum) < 0) {
            BigDecimal supplement = minimum.subtract(total).setScale(2, RoundingMode.HALF_UP);
            int last = segments.size() - 1;
            Segment tail = segments.get(last);
            BigDecimal newService = tail.serviceFeeAmount().add(supplement);
            BigDecimal newTotal = tail.electricityAmount().add(newService);
            segments.set(last, new Segment(tail.segmentNo(), tail.timeType(), tail.start(), tail.end(),
                    tail.ruleId(), tail.energyKwh(), tail.electricityPriceSnapshot(),
                    tail.serviceFeeModeSnapshot(), tail.serviceFeePriceSnapshot(),
                    tail.electricityAmount(), newService, newTotal));
            total = total.add(supplement);
        }
        return new Result(false, segments, total.setScale(2, RoundingMode.HALF_UP));
    }

    private List<Instant> boundaries(Instant start, Instant end, List<Period> periods, List<Rule> rules) {
        TreeSet<Instant> values = new TreeSet<>();
        values.add(start);
        values.add(end);

        LocalDate firstDate = start.atZone(TimeSupport.SHANGHAI).toLocalDate().minusDays(1);
        LocalDate lastDate = end.atZone(TimeSupport.SHANGHAI).toLocalDate().plusDays(1);
        for (LocalDate date = firstDate; !date.isAfter(lastDate); date = date.plusDays(1)) {
            Instant midnight = date.plusDays(1).atStartOfDay(TimeSupport.SHANGHAI).toInstant();
            addInside(values, midnight, start, end);
            for (Period period : periods) {
                ZonedDateTime periodStart = ZonedDateTime.of(date, period.start(), TimeSupport.SHANGHAI);
                addInside(values, periodStart.toInstant(), start, end);
                ZonedDateTime periodEnd;
                if (period.endOfDay()) {
                    periodEnd = date.plusDays(1).atStartOfDay(TimeSupport.SHANGHAI);
                } else if (period.end().isAfter(period.start())) {
                    periodEnd = ZonedDateTime.of(date, period.end(), TimeSupport.SHANGHAI);
                } else {
                    periodEnd = ZonedDateTime.of(date.plusDays(1), period.end(), TimeSupport.SHANGHAI);
                }
                addInside(values, periodEnd.toInstant(), start, end);
            }
        }
        for (Rule rule : rules) {
            addInside(values, rule.effectiveFrom(), start, end);
            if (rule.effectiveTo() != null) {
                addInside(values, rule.effectiveTo(), start, end);
            }
        }
        return new ArrayList<>(values);
    }

    private void addInside(TreeSet<Instant> values, Instant value, Instant start, Instant end) {
        if (value != null && value.isAfter(start) && value.isBefore(end)) {
            values.add(value);
        }
    }

    private Period periodAt(Instant instant, List<Period> periods) {
        LocalTime time = instant.atZone(TimeSupport.SHANGHAI).toLocalTime();
        for (Period period : periods) {
            if (period.endOfDay()) {
                if (!time.isBefore(period.start())) {
                    return period;
                }
            } else if (period.end().isAfter(period.start())) {
                if (!time.isBefore(period.start()) && time.isBefore(period.end())) {
                    return period;
                }
            } else if (!time.isBefore(period.start()) || time.isBefore(period.end())) {
                return period;
            }
        }
        return null;
    }

    private Rule ruleAt(Instant instant, String timeType, List<Rule> rules) {
        return rules.stream()
                .filter(rule -> timeType == null || rule.timeType().equals(timeType))
                .filter(rule -> !instant.isBefore(rule.effectiveFrom()))
                .filter(rule -> rule.effectiveTo() == null || instant.isBefore(rule.effectiveTo()))
                .max(Comparator.comparing(Rule::effectiveFrom).thenComparingLong(Rule::ruleId))
                .orElse(null);
    }

    private BigDecimal[] allocateEnergy(BigDecimal totalEnergy, List<Interval> intervals, long totalMillis) {
        BigDecimal[] result = new BigDecimal[intervals.size()];
        BigDecimal allocated = BigDecimal.ZERO;
        for (int i = 0; i < intervals.size(); i++) {
            if (i == intervals.size() - 1) {
                result[i] = totalEnergy.setScale(3, RoundingMode.HALF_UP).subtract(allocated);
            } else {
                BigDecimal part = totalEnergy.multiply(BigDecimal.valueOf(intervals.get(i).millis()))
                        .divide(BigDecimal.valueOf(totalMillis), 3, RoundingMode.DOWN);
                result[i] = part;
                allocated = allocated.add(part);
            }
        }
        return result;
    }

    private record Interval(Instant start, Instant end, String timeType, Rule rule, long millis) {
    }
}
