package com.evcharging.billing.controller;

import com.evcharging.billing.dto.BillingRequests;
import com.evcharging.billing.dto.BillingViews;
import com.evcharging.billing.service.PaymentService;
import com.evcharging.common.ApiResponse;
import com.evcharging.security.CurrentActor;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PaymentController {
    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/api/payments/{paymentId}/refunds")
    public ResponseEntity<ApiResponse<BillingViews.Refund>> refund(
            @AuthenticationPrincipal CurrentActor actor, @PathVariable long paymentId,
            @Valid @RequestBody BillingRequests.Refund request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>("OK", "退款成功", paymentService.refund(actor, paymentId, request)));
    }
}
