package com.evcharging.billing.controller;

import com.evcharging.billing.dto.BillingRequests;
import com.evcharging.billing.dto.BillingViews;
import com.evcharging.billing.service.ChargingOrderService;
import com.evcharging.billing.service.PaymentService;
import com.evcharging.common.ApiResponse;
import com.evcharging.common.PageResult;
import com.evcharging.security.CurrentActor;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChargingOrderController {
    private final ChargingOrderService orderService;
    private final PaymentService paymentService;

    public ChargingOrderController(ChargingOrderService orderService, PaymentService paymentService) {
        this.orderService = orderService;
        this.paymentService = paymentService;
    }

    @PostMapping("/api/orders")
    public ResponseEntity<ApiResponse<BillingViews.Order>> start(
            @BillingActor CurrentActor actor,
            @Valid @RequestBody BillingRequests.StartOrder request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>("OK", "充电已开始", orderService.start(actor, request)));
    }

    @GetMapping("/api/orders")
    public ApiResponse<PageResult<BillingViews.Order>> list(
            @BillingActor CurrentActor actor,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long stationId,
            @RequestParam(required = false) OffsetDateTime from,
            @RequestParam(required = false) OffsetDateTime to,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        return new ApiResponse<>("OK", "成功",
                orderService.list(actor, status, stationId, from, to, page, pageSize));
    }

    @GetMapping("/api/orders/{orderId}")
    public ApiResponse<BillingViews.Order> get(@BillingActor CurrentActor actor,
                                                @PathVariable long orderId) {
        return new ApiResponse<>("OK", "成功", orderService.get(actor, orderId));
    }

    @PostMapping("/api/orders/{orderId}/meter")
    public ApiResponse<BillingViews.Order> meter(@BillingActor CurrentActor actor, @PathVariable long orderId,
                                                  @Valid @RequestBody BillingRequests.MeterReading reading) {
        return new ApiResponse<>("OK", "电量已记录", orderService.recordMeter(actor, orderId, reading));
    }

    @PostMapping("/api/orders/{orderId}/disconnect")
    public ApiResponse<BillingViews.Order> disconnect(@BillingActor CurrentActor actor, @PathVariable long orderId) {
        return new ApiResponse<>("OK", "断连订单已送人工复核", orderService.disconnect(actor, orderId));
    }

    @PostMapping("/api/orders/{orderId}/stop")
    public ApiResponse<BillingViews.Order> stop(@BillingActor CurrentActor actor,
                                                 @PathVariable long orderId,
                                                 @RequestBody(required = false) BillingRequests.StopOrder request) {
        return new ApiResponse<>("OK", "充电已结束", orderService.stop(actor, orderId, request));
    }

    @PostMapping("/api/orders/{orderId}/cancel")
    public ApiResponse<BillingViews.Order> cancel(@BillingActor CurrentActor actor,
                                                   @PathVariable long orderId,
                                                   @Valid @RequestBody BillingRequests.CancelOrder request) {
        return new ApiResponse<>("OK", "订单已取消", orderService.cancel(actor, orderId, request));
    }

    @GetMapping("/api/orders/{orderId}/billing-details")
    public ApiResponse<PageResult<BillingViews.BillingSegment>> billingDetails(
            @BillingActor CurrentActor actor, @PathVariable long orderId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        return new ApiResponse<>("OK", "成功",
                orderService.billingDetails(actor, orderId, page, pageSize));
    }

    @PostMapping("/api/orders/{orderId}/payments")
    public ResponseEntity<ApiResponse<BillingViews.Payment>> pay(
            @BillingActor CurrentActor actor, @PathVariable long orderId,
            @Valid @RequestBody BillingRequests.Payment request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>("OK", "支付成功", paymentService.pay(actor, orderId, request)));
    }

    @GetMapping("/api/orders/{orderId}/payments")
    public ApiResponse<PageResult<BillingViews.Payment>> payments(
            @BillingActor CurrentActor actor, @PathVariable long orderId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        return new ApiResponse<>("OK", "成功",
                paymentService.listPayments(actor, orderId, page, pageSize));
    }

    @GetMapping("/api/orders/{orderId}/refunds")
    public ApiResponse<PageResult<BillingViews.Refund>> refunds(
            @BillingActor CurrentActor actor, @PathVariable long orderId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        return new ApiResponse<>("OK", "成功",
                paymentService.listRefunds(actor, orderId, status, page, pageSize));
    }

    @PostMapping("/api/orders/{orderId}/review")
    public ApiResponse<BillingViews.Order> review(@BillingActor CurrentActor actor,
                                                   @PathVariable long orderId,
                                                   @Valid @RequestBody BillingRequests.Review request) {
        return new ApiResponse<>("OK", "审核完成", orderService.review(actor, orderId, request));
    }
}
