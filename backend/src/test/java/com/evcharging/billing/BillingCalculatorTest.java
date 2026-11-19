package com.evcharging.billing;

import static org.assertj.core.api.Assertions.assertThat;

import com.evcharging.billing.service.BillingCalculator;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class BillingCalculatorTest {
    private final BillingCalculator calculator = new BillingCalculator();

    private final List<BillingCalculator.Period> periods = List.of(
            new BillingCalculator.Period("VALLEY", LocalTime.MIDNIGHT, LocalTime.of(8, 0), false),
            new BillingCalculator.Period("FLAT", LocalTime.of(8, 0), LocalTime.of(18, 0), false),
            new BillingCalculator.Period("PEAK", LocalTime.of(18, 0), LocalTime.MIDNIGHT, true));

    private BillingCalculator.Rule rule(long id, String type, String electricity, String service,
                                         String mode, int freeMinutes, String minimum) {
        return new BillingCalculator.Rule(id, type, new BigDecimal(electricity),
                new BigDecimal(service), mode, freeMinutes, new BigDecimal(minimum),
                Instant.parse("2026-01-01T00:00:00Z"), null);
    }

    @Test
    void calculatesByEnergyWithinOneFlatSegment() {
        BillingCalculator.Result result = calculator.calculate(
                Instant.parse("2026-11-30T04:00:00Z"),
                Instant.parse("2026-11-30T05:00:00Z"),
                new BigDecimal("10"),
                periods,
                List.of(rule(1, "FLAT", "2.0000", "0.5000", "BY_ENERGY", 0, "0.00")));

        assertThat(result.missingRule()).isFalse();
        assertThat(result.segments()).hasSize(1);
        assertThat(result.segments().get(0).totalAmount()).isEqualByComparingTo("25.00");
        assertThat(result.totalAmount()).isEqualByComparingTo("25.00");
    }

    @Test
    void splitsAtPeakBoundaryAndAllocatesEnergyByDuration() {
        BillingCalculator.Result result = calculator.calculate(
                Instant.parse("2026-11-30T09:30:00Z"),
                Instant.parse("2026-11-30T10:30:00Z"),
                new BigDecimal("12"),
                periods,
                List.of(
                        rule(1, "FLAT", "2.0000", "0.5000", "BY_ENERGY", 0, "0.00"),
                        rule(2, "PEAK", "3.0000", "0.8000", "BY_ENERGY", 0, "0.00")));

        assertThat(result.segments()).hasSize(2);
        assertThat(result.segments().get(0).timeType()).isEqualTo("FLAT");
        assertThat(result.segments().get(0).energyKwh()).isEqualByComparingTo("6.000");
        assertThat(result.segments().get(0).totalAmount()).isEqualByComparingTo("15.00");
        assertThat(result.segments().get(1).timeType()).isEqualTo("PEAK");
        assertThat(result.segments().get(1).energyKwh()).isEqualByComparingTo("6.000");
        assertThat(result.segments().get(1).totalAmount()).isEqualByComparingTo("22.80");
        assertThat(result.totalAmount()).isEqualByComparingTo("37.80");
    }

    @Test
    void durationServiceFeeSubtractsFreeMinutes() {
        BillingCalculator.Result result = calculator.calculate(
                Instant.parse("2026-11-30T04:00:00Z"),
                Instant.parse("2026-11-30T05:00:00Z"),
                new BigDecimal("10"),
                periods,
                List.of(rule(1, "FLAT", "2.0000", "1.2000", "BY_DURATION", 30, "0.00")));

        assertThat(result.segments().get(0).serviceFeeAmount()).isEqualByComparingTo("36.00");
        assertThat(result.totalAmount()).isEqualByComparingTo("56.00");
    }

    @Test
    void appliesWholeOrderMinimumToLastSegment() {
        BillingCalculator.Result result = calculator.calculate(
                Instant.parse("2026-11-30T04:00:00Z"),
                Instant.parse("2026-11-30T04:10:00Z"),
                new BigDecimal("1"),
                periods,
                List.of(rule(1, "FLAT", "2.0000", "3.0000", "BY_ENERGY", 0, "100.00")));

        assertThat(result.totalAmount()).isEqualByComparingTo("100.00");
        assertThat(result.segments().get(0).serviceFeeAmount()).isEqualByComparingTo("98.00");
        assertThat(result.segments().get(0).electricityAmount()
                .add(result.segments().get(0).serviceFeeAmount()))
                .isEqualByComparingTo(result.segments().get(0).totalAmount());
    }

    @Test
    void energyAllocationKeepsThreeDecimalTotalExact() {
        BillingCalculator.Result result = calculator.calculate(
                Instant.parse("2026-11-30T09:50:00Z"),
                Instant.parse("2026-11-30T10:10:01Z"),
                new BigDecimal("10.001"),
                periods,
                List.of(
                        rule(1, "FLAT", "2.0000", "0.5000", "BY_ENERGY", 0, "0.00"),
                        rule(2, "PEAK", "3.0000", "0.8000", "BY_ENERGY", 0, "0.00")));
        assertThat(result.segments()).hasSize(2);
        BigDecimal sum = result.segments().stream().map(BillingCalculator.Segment::energyKwh)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum).isEqualByComparingTo("10.001");
    }

    @Test
    void reportsMissingRuleInsteadOfZeroPrice() {
        BillingCalculator.Result result = calculator.calculate(
                Instant.parse("2026-11-30T11:00:00Z"),
                Instant.parse("2026-11-30T12:00:00Z"),
                new BigDecimal("5"),
                periods,
                List.of(rule(1, "FLAT", "2.0000", "0.5000", "BY_ENERGY", 0, "0.00")));

        assertThat(result.missingRule()).isTrue();
        assertThat(result.segments()).isEmpty();
    }
}
