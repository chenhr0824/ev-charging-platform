package com.evcharging.billing.service.facade;

import com.evcharging.billing.dto.BillingFactViews;
import com.evcharging.billing.entity.ChargingOrder;
import com.evcharging.billing.mapper.ChargingOrderMapper;
import com.evcharging.billing.mapper.PaymentRecordMapper;
import com.evcharging.billing.mapper.PaymentRefundMapper;
import com.evcharging.billing.service.ChargingOrderService;
import com.evcharging.billing.service.PaymentService;
import com.evcharging.common.BusinessException;
import com.evcharging.common.PageResult;
import com.evcharging.common.PageSupport;
import com.evcharging.common.TimeSupport;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class BillingFactFacadeImpl implements BillingFactFacade {
    private final ChargingOrderMapper orderMapper;
    private final PaymentRecordMapper paymentMapper;
    private final PaymentRefundMapper refundMapper;
    private final ChargingOrderService orderService;
    private final PaymentService paymentService;

    public BillingFactFacadeImpl(ChargingOrderMapper orderMapper,
                                 PaymentRecordMapper paymentMapper,
                                 PaymentRefundMapper refundMapper,
                                 ChargingOrderService orderService,
                                 PaymentService paymentService) {
        this.orderMapper = orderMapper;
        this.paymentMapper = paymentMapper;
        this.refundMapper = refundMapper;
        this.orderService = orderService;
        this.paymentService = paymentService;
    }

    @Override
    public BillingFactViews.OrderFacts getOrderFacts(long orderId) {
        ChargingOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw BusinessException.notFound("订单不存在");
        }
        return new BillingFactViews.OrderFacts(orderService.orderView(order),
                orderService.allBillingDetails(orderId),
                paymentMapper.selectAllByOrder(orderId).stream().map(paymentService::paymentView).toList(),
                refundMapper.selectAllByOrder(orderId).stream().map(paymentService::refundView).toList());
    }

    @Override
    public PageResult<BillingFactViews.PeriodOrderFacts> pagePeriodFacts(long operatorId, Long stationId,
                                                                          String period, int page, int pageSize) {
        YearMonth yearMonth;
        try {
            yearMonth = YearMonth.parse(period);
        } catch (RuntimeException failure) {
            throw BusinessException.validation("period 格式应为 YYYY-MM");
        }
        LocalDate firstDay = yearMonth.atDay(1);
        LocalDateTime from = TimeSupport.toDatabase(
                firstDay.atStartOfDay(TimeSupport.SHANGHAI).toInstant());
        LocalDateTime to = TimeSupport.toDatabase(
                firstDay.plusMonths(1).atStartOfDay(TimeSupport.SHANGHAI).toInstant());
        int currentPage = PageSupport.page(page);
        int size = PageSupport.pageSize(pageSize);

        List<BillingFactViews.PeriodOrderFacts> items = orderMapper
                .selectPeriodCandidates(operatorId, stationId, from, to,
                        PageSupport.offset(currentPage, size), size)
                .stream().map(order -> periodFacts(order, from, to)).toList();
        long total = orderMapper.countPeriodCandidates(operatorId, stationId, from, to);
        return new PageResult<>(items, total, currentPage, size);
    }

    private BillingFactViews.PeriodOrderFacts periodFacts(ChargingOrder order,
                                                           LocalDateTime from, LocalDateTime to) {
        boolean endsInPeriod = order.endTime != null
                && !order.endTime.isBefore(from) && order.endTime.isBefore(to);
        BigDecimal energy = endsInPeriod ? order.energyKwh : BigDecimal.ZERO.setScale(3);
        return new BillingFactViews.PeriodOrderFacts(order.id, order.userId,
                order.stationIdSnapshot, order.operatorIdSnapshot,
                order.endTime == null ? null : TimeSupport.toClient(order.endTime),
                energy.setScale(3),
                orderService.allBillingDetails(order.id),
                paymentMapper.selectByOrderBetween(order.id, from, to).stream()
                        .map(paymentService::paymentView).toList(),
                refundMapper.selectSucceededByOrderBetween(order.id, from, to).stream()
                        .map(paymentService::refundView).toList(),
                paymentMapper.selectAllByOrder(order.id).stream()
                        .map(paymentService::paymentView).toList(),
                refundMapper.selectSucceededByOrder(order.id).stream()
                        .map(paymentService::refundView).toList());
    }
}
