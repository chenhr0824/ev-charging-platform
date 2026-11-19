package com.evcharging.billing.service;

import com.evcharging.billing.dto.BillingViews;
import com.evcharging.billing.mapper.BillingSummaryMapper;
import com.evcharging.common.BusinessException;
import com.evcharging.common.TimeSupport;
import com.evcharging.security.CurrentActor;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BillingSummaryService {
    private final BillingSummaryMapper mapper;
    private final BillingAccess access;

    public BillingSummaryService(BillingSummaryMapper mapper, BillingAccess access) {
        this.mapper = mapper;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public BillingViews.Summary summary(CurrentActor actor, Long stationId,
                                        OffsetDateTime from, OffsetDateTime to) {
        if (from == null || to == null) {
            throw BusinessException.validation("from 和 to 必填");
        }
        LocalDateTime fromTime = TimeSupport.toDatabase(from.toInstant());
        LocalDateTime toTime = TimeSupport.toDatabase(to.toInstant());
        if (!toTime.isAfter(fromTime)) {
            throw BusinessException.invalidTimeRange("查询结束时间必须晚于开始时间");
        }
        Long userId = access.ownerScope(actor);
        List<Long> operatorIds = access.operatorScope(actor);
        BillingSummaryRow orders = mapper.selectOrderAggregate(stationId, fromTime, toTime,
                userId, null, operatorIds);
        BigDecimal paid = value(mapper.sumPayments(stationId, fromTime, toTime, userId, null, operatorIds));
        BigDecimal refund = value(mapper.sumRefunds(stationId, fromTime, toTime, userId, null, operatorIds));
        return new BillingViews.Summary(orders.orderCount,
                scale(value(orders.energyKwh), 3),
                scale(value(orders.totalAmount), 2),
                scale(value(orders.discountAmount), 2),
                scale(value(orders.payableAmount), 2),
                scale(paid, 2), scale(refund, 2), scale(paid.subtract(refund), 2));
    }

    private BigDecimal value(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }

    private BigDecimal scale(BigDecimal amount, int digits) {
        return amount.setScale(digits, RoundingMode.HALF_UP);
    }
}
