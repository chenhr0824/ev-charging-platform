package com.evcharging.billing.service;

import com.evcharging.billing.dto.BillingRequests;
import com.evcharging.billing.dto.BillingViews;
import com.evcharging.billing.entity.ChargingOrder;
import com.evcharging.billing.entity.OrderBillingDetail;
import com.evcharging.billing.integration.AssetPort;
import com.evcharging.billing.integration.MemberPort;
import com.evcharging.billing.mapper.ChargingOrderMapper;
import com.evcharging.billing.mapper.OrderBillingDetailMapper;
import com.evcharging.billing.mapper.PaymentRecordMapper;
import com.evcharging.billing.mapper.PaymentRefundMapper;
import com.evcharging.common.BusinessException;
import com.evcharging.common.PageResult;
import com.evcharging.common.PageSupport;
import com.evcharging.common.TimeSupport;
import com.evcharging.security.CurrentActor;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChargingOrderService {
    private static final Logger log = LoggerFactory.getLogger(ChargingOrderService.class);
    private static final Set<String> ORDER_STATUSES = Set.of(
            "CHARGING", "PENDING_PAYMENT", "PAID", "CANCELLED", "REVIEWING");

    private final ChargingOrderMapper orderMapper;
    private final OrderBillingDetailMapper detailMapper;
    private final PaymentRecordMapper paymentMapper;
    private final PaymentRefundMapper refundMapper;
    private final ChargingRuleService ruleService;
    private final BillingCalculator calculator;
    private final AssetPort assetPort;
    private final MemberPort memberPort;
    private final BillingAccess access;
    private final BusinessNumberGenerator numbers;
    private final EnergyMeter meter;
    private final Clock clock;

    public ChargingOrderService(ChargingOrderMapper orderMapper,
                                OrderBillingDetailMapper detailMapper,
                                PaymentRecordMapper paymentMapper,
                                PaymentRefundMapper refundMapper,
                                ChargingRuleService ruleService,
                                BillingCalculator calculator,
                                AssetPort assetPort,
                                MemberPort memberPort,
                                BillingAccess access,
                                BusinessNumberGenerator numbers,
                                EnergyMeter meter,
                                Clock clock) {
        this.orderMapper = orderMapper;
        this.detailMapper = detailMapper;
        this.paymentMapper = paymentMapper;
        this.refundMapper = refundMapper;
        this.ruleService = ruleService;
        this.calculator = calculator;
        this.assetPort = assetPort;
        this.memberPort = memberPort;
        this.access = access;
        this.numbers = numbers;
        this.meter = meter;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BillingViews.Order start(CurrentActor actor, BillingRequests.StartOrder request) {
        access.requireOrdersSelf(actor);
        if (actor.memberUserId() == null) {
            throw BusinessException.forbidden("MEMBER_REQUIRED", "当前账号没有会员身份，不能开充");
        }
        Instant now = clock.instant();
        LocalDate periodStart = now.atZone(TimeSupport.SHANGHAI).toLocalDate().withDayOfMonth(1);

        MemberPort.StartEligibility eligibility =
                memberPort.lockAndValidateStart(actor, request.vehicleId(), periodStart);
        AssetPort.GunContext gun = assetPort.claimGun(request.gunId(),
                "billing-start-" + UUID.randomUUID(), actor);

        ChargingOrder order = new ChargingOrder();
        order.orderNo = numbers.orderNo();
        order.userId = eligibility.userId();
        order.vehicleId = eligibility.vehicleId();
        order.gunId = gun.gunId();
        order.stationIdSnapshot = gun.stationId();
        order.operatorIdSnapshot = gun.operatorId();
        order.fleetIdSnapshot = eligibility.fleetId();
        order.quotaPeriodStart = eligibility.quotaPeriodStart();
        order.quotaReservedAmount = eligibility.quotaReservedAmount();
        order.startTime = TimeSupport.toDatabase(now);
        order.endTime = null;
        order.energyKwh = BigDecimal.ZERO.setScale(3);
        order.startSoc = null;
        order.endSoc = null;
        order.status = "CHARGING";
        order.totalAmount = BigDecimal.ZERO.setScale(2);
        order.discountAmount = BigDecimal.ZERO.setScale(2);
        order.payableAmount = BigDecimal.ZERO.setScale(2);
        try {
            orderMapper.insert(order);
        } catch (DuplicateKeyException failure) {
            throw BusinessException.conflict("GUN_UNAVAILABLE", "该充电枪已有进行中的订单");
        }
        log.info("订单 {} 开始充电 gunId={} userId={}", order.orderNo, gun.gunId(), eligibility.userId());
        return orderView(orderMapper.selectById(order.id));
    }

    public PageResult<BillingViews.Order> list(CurrentActor actor, String status, Long stationId,
                                                OffsetDateTime from, OffsetDateTime to,
                                                Integer page, Integer pageSize) {
        if (status != null && !ORDER_STATUSES.contains(status)) {
            throw BusinessException.validation("status 不是合法的订单状态");
        }
        Long userId = access.ownerScope(actor);
        List<Long> operatorIds = access.operatorScope(actor);
        LocalDateTime fromTime = from == null ? null : TimeSupport.toDatabase(from.toInstant());
        LocalDateTime toTime = to == null ? null : TimeSupport.toDatabase(to.toInstant());
        if (fromTime != null && toTime != null && !toTime.isAfter(fromTime)) {
            throw BusinessException.invalidTimeRange("查询结束时间必须晚于开始时间");
        }
        int currentPage = PageSupport.page(page);
        int size = PageSupport.pageSize(pageSize);
        List<BillingViews.Order> items = orderMapper
                .selectPage(status, stationId, fromTime, toTime, userId, null, operatorIds,
                        PageSupport.offset(currentPage, size), size)
                .stream().map(this::orderView).toList();
        long total = orderMapper.countPage(status, stationId, fromTime, toTime, userId, null, operatorIds);
        return new PageResult<>(items, total, currentPage, size);
    }

    public BillingViews.Order get(CurrentActor actor, long orderId) {
        ChargingOrder order = orderMapper.selectById(orderId);
        access.requireRead(actor, order);
        return orderView(order);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BillingViews.Order stop(CurrentActor actor, long orderId, BillingRequests.StopOrder request) {
        return finish(actor, orderId, request, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BillingViews.Order recordMeter(CurrentActor actor, long orderId, BillingRequests.MeterReading reading) {
        access.requireBillingManage(actor);
        ChargingOrder order = orderMapper.selectByIdForUpdate(orderId);
        access.requireRead(actor, order);
        LocalDateTime at = TimeSupport.toDatabase(reading.collectedAt().toInstant().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        if (!"CHARGING".equals(order.status) || !at.isAfter(order.startTime)
                || at.isAfter(TimeSupport.toDatabase(clock.instant()))
                || reading.energyKwh().compareTo(order.energyKwh) < 0
                || (order.lastMeterAt != null && (at.isBefore(order.lastMeterAt)
                || (at.equals(order.lastMeterAt) && reading.energyKwh().compareTo(order.energyKwh) != 0)))) {
            throw BusinessException.conflict("STATE_CONFLICT", "读数状态、电量或时间顺序无效");
        }
        order.lastMeterAt = at;
        order.energyKwh = reading.energyKwh();
        orderMapper.updateMeter(order);
        return orderView(orderMapper.selectById(orderId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BillingViews.Order disconnect(CurrentActor actor, long orderId) {
        access.requireBillingManage(actor);
        return finish(actor, orderId, null, true);
    }

    /**
     * 共享锁序：定位会员与设备后，依次锁会员/车队、桩枪、订单。
     * 设备锁由 A 的 lockGunForStop 复用，后续 refreshAvailability 不会倒序抢锁。
     */
    private ChargingOrder lockForStop(CurrentActor actor, long orderId) {
        ChargingOrder located = orderMapper.selectById(orderId);
        access.requireRead(actor, located);
        if (!"CHARGING".equals(located.status)) {
            throw BusinessException.conflict("STATE_CONFLICT", "订单已不在充电中");
        }
        memberPort.lockForStop(located.userId, located.fleetIdSnapshot);
        assetPort.lockForStop(located.gunId);
        ChargingOrder order = orderMapper.selectByIdForUpdate(orderId);
        access.requireRead(actor, order);
        if (!"CHARGING".equals(order.status)) {
            throw BusinessException.conflict("STATE_CONFLICT", "订单已不在充电中");
        }
        return order;
    }

    private BillingViews.Order finish(CurrentActor actor, long orderId, BillingRequests.StopOrder request,
                                      boolean disconnected) {
        ChargingOrder order = lockForStop(actor, orderId);
        Instant start = TimeSupport.toInstant(order.startTime);
        Instant end = disconnected && order.lastMeterAt != null ? TimeSupport.toInstant(order.lastMeterAt) : clock.instant();
        if (!end.isAfter(start)) {
            end = start.plusMillis(1);
        }
        BigDecimal energy = order.lastMeterAt != null || disconnected ? order.energyKwh : meter.readEndEnergy(order, end);
        ChargingRuleService.PricingContext pricing =
                ruleService.loadPricingContext(order.stationIdSnapshot, start, end);
        BillingCalculator.Result result = calculator.calculate(start, end, energy,
                pricing.periods(), pricing.rules());

        order.endTime = TimeSupport.toDatabase(end);
        order.energyKwh = energy.setScale(3, RoundingMode.HALF_UP);
        if (result.missingRule()) {
            order.status = "REVIEWING";
            order.totalAmount = BigDecimal.ZERO.setScale(2);
            order.discountAmount = BigDecimal.ZERO.setScale(2);
            order.payableAmount = BigDecimal.ZERO.setScale(2);
            orderMapper.updateAfterStop(order);
            assetPort.refreshAvailability(order.gunId, "billing",
                    "billing-stop-" + orderId, actor);
            log.warn("订单 {} 缺少覆盖全部时段的计费规则，进入 REVIEWING", order.orderNo);
            return orderView(orderMapper.selectById(orderId));
        }

        BigDecimal discount = BigDecimal.ZERO.setScale(2);
        if (result.totalAmount().signum() > 0 && request != null && request.couponIssueId() != null) {
            MemberPort.CouponResult coupon = memberPort.redeemCoupon(order.userId, order.id,
                    order.stationIdSnapshot, request.couponIssueId(), result.totalAmount(), end, actor);
            discount = coupon.discountAmount().setScale(2, RoundingMode.HALF_UP);
        }
        if (discount.compareTo(result.totalAmount()) > 0) {
            discount = result.totalAmount();
        }
        BigDecimal payable = result.totalAmount().subtract(discount).setScale(2, RoundingMode.HALF_UP);

        List<OrderBillingDetail> details = new ArrayList<>();
        for (BillingCalculator.Segment segment : result.segments()) {
            OrderBillingDetail detail = new OrderBillingDetail();
            detail.orderId = order.id;
            detail.segmentNo = segment.segmentNo();
            detail.timeType = segment.timeType();
            detail.segmentStartAt = TimeSupport.toDatabase(segment.start());
            detail.segmentEndAt = TimeSupport.toDatabase(segment.end());
            detail.ruleId = segment.ruleId();
            detail.energyKwh = segment.energyKwh();
            detail.electricityPriceSnapshot = segment.electricityPriceSnapshot();
            detail.serviceFeeModeSnapshot = segment.serviceFeeModeSnapshot();
            detail.serviceFeePriceSnapshot = segment.serviceFeePriceSnapshot();
            detail.electricityAmount = segment.electricityAmount();
            detail.serviceFeeAmount = segment.serviceFeeAmount();
            detail.totalAmount = segment.totalAmount();
            details.add(detail);
        }
        detailMapper.insertBatch(details);

        order.status = disconnected ? "REVIEWING" : (payable.signum() == 0 ? "PAID" : "PENDING_PAYMENT");
        order.totalAmount = result.totalAmount();
        order.discountAmount = discount;
        order.payableAmount = payable;
        orderMapper.updateAfterStop(order);
        assetPort.refreshAvailability(order.gunId, "billing", "billing-stop-" + orderId, actor);
        log.info("订单 {} 结束计费，{} 段，合计 {}，应付 {}", order.orderNo,
                details.size(), order.totalAmount, order.payableAmount);
        return orderView(orderMapper.selectById(orderId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BillingViews.Order cancel(CurrentActor actor, long orderId, BillingRequests.CancelOrder request) {
        ChargingOrder order = lockForStop(actor, orderId);
        if (order.energyKwh.signum() != 0) {
            throw BusinessException.conflict("STATE_CONFLICT", "订单已有实际电量，不能取消");
        }
        BigDecimal paid = paymentMapper.sumPaidByOrder(orderId);
        if (paid != null && paid.signum() > 0) {
            throw BusinessException.conflict("STATE_CONFLICT", "订单已有支付，不能取消");
        }
        orderMapper.updateStatus(orderId, "CANCELLED");
        assetPort.refreshAvailability(order.gunId, "billing", "billing-cancel-" + orderId, actor);
        log.info("订单 {} 已取消，原因：{}", order.orderNo, request.reason());
        return orderView(orderMapper.selectById(orderId));
    }

    public List<BillingViews.BillingSegment> allBillingDetails(long orderId) {
        return detailMapper.selectAllByOrder(orderId).stream().map(this::segmentView).toList();
    }

    public PageResult<BillingViews.BillingSegment> billingDetails(CurrentActor actor, long orderId,
                                                                   Integer page, Integer pageSize) {
        ChargingOrder order = orderMapper.selectById(orderId);
        access.requireRead(actor, order);
        int currentPage = PageSupport.page(page);
        int size = PageSupport.pageSize(pageSize);
        List<BillingViews.BillingSegment> items = detailMapper
                .selectPageByOrder(orderId, PageSupport.offset(currentPage, size), size)
                .stream().map(this::segmentView).toList();
        long total = detailMapper.countByOrder(orderId);
        return new PageResult<>(items, total, currentPage, size);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BillingViews.Order review(CurrentActor actor, long orderId, BillingRequests.Review request) {
        access.requireBillingManage(actor);
        ChargingOrder order = orderMapper.selectByIdForUpdate(orderId);
        access.requireRead(actor, order);
        if (!"REVIEWING".equals(order.status)) {
            throw BusinessException.conflict("STATE_CONFLICT", "只有 REVIEWING 订单可以审核");
        }
        if ("REJECT".equals(request.decision())) {
            log.info("订单 {} 审核驳回：{}", order.orderNo, request.comment());
            return orderView(orderMapper.selectById(orderId));
        }
        if (order.endTime == null) {
            throw BusinessException.conflict("STATE_CONFLICT", "订单缺少结束时间，不能重算");
        }
        Instant start = TimeSupport.toInstant(order.startTime);
        Instant end = TimeSupport.toInstant(order.endTime);
        ChargingRuleService.PricingContext pricing =
                ruleService.loadPricingContext(order.stationIdSnapshot, start, end);
        BillingCalculator.Result result = calculator.calculate(start, end, order.energyKwh,
                pricing.periods(), pricing.rules());
        if (result.missingRule()) {
            throw BusinessException.conflict("PRICING_RULE_MISSING", "仍缺少覆盖全部时段的计费规则");
        }
        detailMapper.deleteByOrder(orderId);
        List<OrderBillingDetail> details = new ArrayList<>();
        for (BillingCalculator.Segment segment : result.segments()) {
            OrderBillingDetail detail = new OrderBillingDetail();
            detail.orderId = orderId;
            detail.segmentNo = segment.segmentNo();
            detail.timeType = segment.timeType();
            detail.segmentStartAt = TimeSupport.toDatabase(segment.start());
            detail.segmentEndAt = TimeSupport.toDatabase(segment.end());
            detail.ruleId = segment.ruleId();
            detail.energyKwh = segment.energyKwh();
            detail.electricityPriceSnapshot = segment.electricityPriceSnapshot();
            detail.serviceFeeModeSnapshot = segment.serviceFeeModeSnapshot();
            detail.serviceFeePriceSnapshot = segment.serviceFeePriceSnapshot();
            detail.electricityAmount = segment.electricityAmount();
            detail.serviceFeeAmount = segment.serviceFeeAmount();
            detail.totalAmount = segment.totalAmount();
            details.add(detail);
        }
        detailMapper.insertBatch(details);
        order.totalAmount = result.totalAmount();
        order.discountAmount = BigDecimal.ZERO.setScale(2);
        order.payableAmount = result.totalAmount();
        order.status = result.totalAmount().signum() == 0 ? "PAID" : "PENDING_PAYMENT";
        orderMapper.updateAfterStop(order);
        log.info("订单 {} 审核通过并重算，审核意见：{}", order.orderNo, request.comment());
        return orderView(orderMapper.selectById(orderId));
    }

    public BillingViews.Order orderView(ChargingOrder order) {
        BigDecimal paid = paymentMapper.sumPaidByOrder(order.id);
        BigDecimal refund = refundMapper.sumSucceededByOrder(order.id);
        paid = paid == null ? BigDecimal.ZERO : paid.setScale(2, RoundingMode.HALF_UP);
        refund = refund == null ? BigDecimal.ZERO : refund.setScale(2, RoundingMode.HALF_UP);
        BigDecimal net = paid.subtract(refund).setScale(2, RoundingMode.HALF_UP);
        BigDecimal remaining = order.payableAmount.subtract(paid);
        if (remaining.signum() < 0) {
            remaining = BigDecimal.ZERO;
        }
        return new BillingViews.Order(order.id, order.orderNo, order.userId, order.vehicleId,
                order.gunId, order.stationIdSnapshot, order.operatorIdSnapshot, order.fleetIdSnapshot,
                order.quotaPeriodStart == null ? null : order.quotaPeriodStart.toString(),
                order.quotaReservedAmount == null ? null : order.quotaReservedAmount.setScale(2),
                TimeSupport.toClient(order.startTime),
                order.endTime == null ? null : TimeSupport.toClient(order.endTime),
                order.energyKwh == null ? null : order.energyKwh.setScale(3, RoundingMode.HALF_UP),
                order.startSoc == null ? null : order.startSoc.setScale(2),
                order.endSoc == null ? null : order.endSoc.setScale(2),
                order.status,
                order.totalAmount.setScale(2, RoundingMode.HALF_UP),
                order.discountAmount.setScale(2, RoundingMode.HALF_UP),
                order.payableAmount.setScale(2, RoundingMode.HALF_UP),
                paid, refund, net, remaining.setScale(2, RoundingMode.HALF_UP),
                TimeSupport.toClient(order.createdAt), TimeSupport.toClient(order.updatedAt));
    }

    private BillingViews.BillingSegment segmentView(OrderBillingDetail detail) {
        return new BillingViews.BillingSegment(detail.id, detail.orderId, detail.segmentNo,
                detail.timeType, TimeSupport.toClient(detail.segmentStartAt),
                TimeSupport.toClient(detail.segmentEndAt), detail.ruleId,
                detail.energyKwh.setScale(3, RoundingMode.HALF_UP),
                detail.electricityPriceSnapshot.setScale(4, RoundingMode.HALF_UP),
                detail.serviceFeeModeSnapshot,
                detail.serviceFeePriceSnapshot.setScale(4, RoundingMode.HALF_UP),
                detail.electricityAmount.setScale(2, RoundingMode.HALF_UP),
                detail.serviceFeeAmount.setScale(2, RoundingMode.HALF_UP),
                detail.totalAmount.setScale(2, RoundingMode.HALF_UP));
    }
}
