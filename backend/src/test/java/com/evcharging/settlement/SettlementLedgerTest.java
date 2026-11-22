package com.evcharging.settlement;

import com.evcharging.billing.dto.BillingFactViews.PeriodOrderFacts;
import com.evcharging.billing.dto.BillingViews.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class SettlementLedgerTest {
    @Test
    void refundInLaterMonthUsesOriginalDiscountedSplit() {
        var paidAt=OffsetDateTime.parse("2026-09-30T23:59:00+08:00");
        var refundAt=paidAt.plusDays(1);
        var segment=new BillingSegment(1L,1L,1,"PEAK",null,null,1L,null,null,null,null,
                new BigDecimal("80"),new BigDecimal("20"),new BigDecimal("100"));
        var payment=new Payment(1L,"p",1L,"demo","t",new BigDecimal("90"),paidAt);
        var refund=new Refund(2L,"r","k",1L,1L,"rt",new BigDecimal("20"),"SUCCEEDED",refundAt,refundAt,"退款");
        var purchaseMonth=new PeriodOrderFacts(1L,1L,1L,1L,paidAt,BigDecimal.TEN,List.of(segment),
                List.of(payment),List.of(),List.of(payment),List.of(refund));
        var refundMonth=new PeriodOrderFacts(1L,1L,1L,1L,paidAt,BigDecimal.ZERO,List.of(segment),
                List.of(),List.of(refund),List.of(payment),List.of(refund));
        var sale=SettlementLedger.amounts(purchaseMonth,new BigDecimal("90"));
        assertThat(sale.electric()).isEqualByComparingTo("72");
        assertThat(sale.service()).isEqualByComparingTo("18");
        assertThat(sale.fee()).isEqualByComparingTo("9");
        var reversal=SettlementLedger.amounts(refundMonth,new BigDecimal("90"));
        assertThat(reversal.electric()).isEqualByComparingTo("-16");
        assertThat(reversal.service()).isEqualByComparingTo("-4");
        assertThat(reversal.fee()).isEqualByComparingTo("-2");
    }
}
